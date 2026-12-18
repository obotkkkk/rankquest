package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.config.ConfigManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.DefaultEconomyService;
import com.rankquest.economy.EconomyManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.module.ModuleManager;
import com.rankquest.permission.PermissionManager;
import com.rankquest.pet.CorePetService;
import com.rankquest.pet.PetConfig;
import com.rankquest.player.PlayerManager;
import com.rankquest.scheduler.SchedulerManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.storage.StorageManager;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import com.rankquest.transaction.TransactionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tich hop Shop <-> Core tax/transaction: gia mua/ban goc khong doi, thue la lop doc lap,
 * mien thue va tat thue deu giu nguyen so tien cu.
 */
class ShopTaxIntegrationTest {

    private DatabaseManager db;

    private record Core(TaxManager taxes, TransactionManager transactions) {
    }

    /** Dung service that cua Core (khong can server) de test ShopPayments. */
    private Core initCore(Path dir, boolean taxEnabled, double buyRate, double sellRate) {
        db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager economy = new EconomyManager(db);
        ServerBankManager bank = new ServerBankManager(db);
        ConfigManager config = new ConfigManager(dir.resolve("rankquest"));
        config.load();
        PermissionManager permissions = new PermissionManager(config);
        RankQuestAPI.init(config, permissions, db, economy);

        SimpleEventBus events = new SimpleEventBus();
        SchedulerManager scheduler = new SchedulerManager(db);
        ModuleManager modules = new ModuleManager(db, events);
        TaxConfig taxConfig = new TaxConfig();
        taxConfig.enabled = taxEnabled;
        taxConfig.defaults.clear();
        taxConfig.defaults.put("shop_buy",
                new TaxConfig.Rule(true, "percentage", buyRate, "0", "0", "0", false, "payer"));
        taxConfig.defaults.put("shop_sell",
                new TaxConfig.Rule(true, "percentage", sellRate, "0", "0", "0", false, "receiver"));
        taxConfig.normalize();
        TaxManager taxes = new TaxManager(db, events, taxConfig);
        AccountStore accounts = new AccountStore(db, economy, bank);
        TransactionManager transactions = new TransactionManager(db, economy, bank, taxes, events,
                scheduler, taxes.currency().id());
        DefaultEconomyService economyService = new DefaultEconomyService(db, accounts,
                transactions, taxes);
        PlayerManager players = new PlayerManager(db);
        CorePetService pets = new CorePetService(db, events, scheduler, new PetConfig());
        StorageManager storage = new StorageManager(db);
        RankQuestAPI.initServices(events, modules, taxes, transactions, economyService, players,
                pets, storage, scheduler);
        return new Core(taxes, transactions);
    }

    @AfterEach
    void close() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    void buyTotalIncludesPayerTax(@TempDir Path dir) {
        initCore(dir, true, 3.0, 1.0);
        BigDecimal total = ShopPayments.expectedBuyTotal("jok", "minecraft:diamond", 1,
                new BigDecimal("1344"));
        assertEquals(0, new BigDecimal("1384.32").compareTo(total));
        assertEquals(0, new BigDecimal("40.32").compareTo(ShopPayments.buyTax("jok",
                "minecraft:diamond", 1, new BigDecimal("1344"))));
    }

    @Test
    void sellNetSubtractsReceiverTax(@TempDir Path dir) {
        initCore(dir, true, 3.0, 1.0);
        BigDecimal net = ShopPayments.expectedSellNet("jok", "minecraft:diamond", 1,
                new BigDecimal("1300"));
        assertEquals(0, new BigDecimal("1287").compareTo(net));
        assertEquals(0, new BigDecimal("13").compareTo(ShopPayments.sellTax("jok",
                "minecraft:diamond", 1, new BigDecimal("1300"))));
    }

    @Test
    void perItemQuantityScalesTax(@TempDir Path dir) {
        initCore(dir, true, 3.0, 1.0);
        BigDecimal total = ShopPayments.expectedBuyTotal("jok", "minecraft:diamond", 16,
                new BigDecimal("21504")); // 1344 * 16
        // 3% cua 21504 = 645.12
        assertEquals(0, new BigDecimal("22149.12").compareTo(total));
    }

    @Test
    void taxDisabledKeepsLegacyAmountsExactly(@TempDir Path dir) {
        initCore(dir, false, 3.0, 1.0);
        assertEquals(0, new BigDecimal("1344").compareTo(ShopPayments.expectedBuyTotal("jok",
                "minecraft:diamond", 1, new BigDecimal("1344"))));
        assertEquals(0, new BigDecimal("1300").compareTo(ShopPayments.expectedSellNet("jok",
                "minecraft:diamond", 1, new BigDecimal("1300"))));
    }

    @Test
    void exemptPlayerPaysNoTax(@TempDir Path dir) {
        Core core = initCore(dir, true, 3.0, 1.0);
        core.taxes().addExemption("jok", "test");
        assertEquals(0, new BigDecimal("1344").compareTo(ShopPayments.expectedBuyTotal("jok",
                "minecraft:diamond", 1, new BigDecimal("1344"))));
        // nguoi khac van bi thue
        assertFalse(new BigDecimal("1344").compareTo(ShopPayments.expectedBuyTotal("khac",
                "minecraft:diamond", 1, new BigDecimal("1344"))) == 0);
    }

    @Test
    void shopTransactionsGoThroughCentralLedgerWithTax(@TempDir Path dir) {
        Core core = initCore(dir, true, 3.0, 1.0);
        EconomyManager economy = RankQuestAPI.economy();
        economy.addDecimalSync("jok", new BigDecimal("5000"), "seed", "seed:1", "test");

        var buy = core.transactions().execute(com.rankquest.api.economy.TransactionRequest.builder()
                .from(com.rankquest.api.economy.AccountRef.playerWallet("jok"))
                .to(com.rankquest.api.economy.AccountRef.serverTreasury())
                .amount(new BigDecimal("1344"))
                .type(com.rankquest.api.economy.TransactionType.SHOP_BUY)
                .taxCategory(com.rankquest.api.tax.TaxCategory.SHOP_BUY)
                .reason(SellCommands.REASON_BUY)
                .idempotencyKey("shop:buy:test:1")
                .build());
        assertTrue(buy.ok(), buy.error());
        assertEquals(0, new BigDecimal("3615.68").compareTo(economy.balanceDecimalSync("jok")));
        // Routing 70/30: quy server nhan 70% thue, phan con lai burn.
        assertEquals(0, new BigDecimal("28.22").compareTo(buy.taxServerBank()));
        assertEquals(0, new BigDecimal("12.10").compareTo(buy.taxBurn()));
        assertEquals(0, BigDecimal.ZERO.compareTo(RankQuestAPI.economyService().getBalance(
                com.rankquest.api.economy.AccountRef.taxTreasury())));

        var sell = core.transactions().execute(com.rankquest.api.economy.TransactionRequest.builder()
                .to(com.rankquest.api.economy.AccountRef.playerWallet("jok"))
                .amount(new BigDecimal("1300"))
                .type(com.rankquest.api.economy.TransactionType.SHOP_SELL)
                .taxCategory(com.rankquest.api.tax.TaxCategory.SHOP_SELL)
                .taxSide("receiver")
                .reason(SellCommands.REASON_SELL)
                .idempotencyKey("shop:sell:test:1")
                .build());
        assertTrue(sell.ok(), sell.error());
        assertEquals(0, new BigDecimal("4902.68").compareTo(economy.balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("9.10").compareTo(sell.taxServerBank()));
        assertEquals(0, new BigDecimal("3.90").compareTo(sell.taxBurn()));
    }

    @Test
    void basePricesAreIndependentFromTax(@TempDir Path dir) {
        initCore(dir, true, 3.0, 1.0);
        // thue khong lam doi gia goc: gia ban < gia mua van giu nguyen
        assertTrue(ShopPayments.expectedSellNet("jok", "minecraft:diamond", 1,
                new BigDecimal("1300")).compareTo(ShopPayments.expectedBuyTotal("jok",
                "minecraft:diamond", 1, new BigDecimal("1344"))) < 0);
    }
}
