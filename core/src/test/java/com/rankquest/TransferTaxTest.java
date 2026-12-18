package com.rankquest;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.scheduler.SchedulerManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import com.rankquest.transaction.TransactionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Thue /pay: 0,5% khi chuyen tu 500.000 tro len, nguoi gui chiu thue, nguoi nhan
 * nhan du so tien duoc chuyen.
 */
class TransferTaxTest {

    private record Env(DatabaseManager db, EconomyManager economy, ServerBankManager bank,
                       TaxManager taxes, TransactionManager tx) {
    }

    private static TaxConfig config() {
        TaxConfig config = new TaxConfig();
        config.enabled = true;
        config.defaults.clear();
        config.defaults.put(TaxCategory.TRANSFER_TAX, new TaxConfig.Rule(true, "percentage", 0.5,
                "0", "0", "0", false, "payer", "500000"));
        config.defaults.put(TaxCategory.TX_TAX, new TaxConfig.Rule(true, "percentage", 0.5,
                "0", "0", "0", false, "receiver", "0"));
        config.normalize();
        return config;
    }

    private static Env env(Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        EconomyManager economy = new EconomyManager(db);
        ServerBankManager bank = new ServerBankManager(db);
        SimpleEventBus events = new SimpleEventBus();
        TaxManager taxes = new TaxManager(db, events, config());
        AccountStore accounts = new AccountStore(db, economy, bank);
        TransactionManager tx = new TransactionManager(db, economy, bank, taxes, events,
                new SchedulerManager(db), "point");
        return new Env(db, economy, bank, taxes, tx);
    }

    private static TaxResult transferTax(TaxManager taxes, String amount) {
        return taxes.calculate(new TaxContext(TaxCategory.TRANSFER_TAX, new BigDecimal(amount), 1,
                AccountRef.playerWallet("jok"), AccountRef.playerWallet("alice"),
                TransactionType.TRANSFER, "jok",
                java.util.Map.of("income_source", IncomeSource.PLAYER_PAY)));
    }

    @Test
    void belowThresholdIsTaxFree(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        assertFalse(transferTax(env.taxes(), "499999").applied());
        assertEquals(0, BigDecimal.ZERO.compareTo(transferTax(env.taxes(), "499999").taxAmount()));
        assertFalse(transferTax(env.taxes(), "300000").applied());
        env.db().close();
    }

    @Test
    void thresholdsFollowSpecification(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        TaxResult at500k = transferTax(env.taxes(), "500000");
        assertTrue(at500k.applied());
        assertEquals(0, new BigDecimal("2500").compareTo(at500k.taxAmount()));
        assertEquals(0, new BigDecimal("502500").compareTo(at500k.finalAmount()),
                "PAYER: nguoi gui tra them thue");

        TaxResult at1m = transferTax(env.taxes(), "1000000");
        assertEquals(0, new BigDecimal("5000").compareTo(at1m.taxAmount()));
        env.db().close();
    }

    @Test
    void receiverGetsFullAmountAndSenderPaysTax(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("2000000"), "seed", "seed:1", "test");
        env.economy().addDecimalSync("alice", BigDecimal.ZERO, "seed", "seed:2", "test");

        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("1000000"))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER_TAX)
                .reason("player.pay")
                .idempotencyKey("pay:jok:alice:1")
                .meta("income_source", IncomeSource.PLAYER_PAY)
                .build());

        assertTrue(result.ok(), result.error());
        assertEquals(0, new BigDecimal("5000").compareTo(result.taxAmount()));
        assertEquals(0, new BigDecimal("995000").compareTo(
                env.economy().balanceDecimalSync("jok")), "nguoi gui tra 1.005.000");
        assertEquals(0, new BigDecimal("1000000").compareTo(
                env.economy().balanceDecimalSync("alice")), "nguoi nhan du so tien");
        // routing 70/30
        assertEquals(0, new BigDecimal("3500").compareTo(result.taxServerBank()));
        assertEquals(0, new BigDecimal("1500").compareTo(result.taxBurn()));
        env.db().close();
    }

    @Test
    void smallTransferMovesExactlyTheAmount(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("100000"), "seed", "seed:3", "test");
        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("499999"))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER_TAX)
                .reason("player.pay")
                .idempotencyKey("pay:jok:alice:2")
                .build());
        assertFalse(result.ok(), "khong du tien");
        assertEquals(0, new BigDecimal("100000").compareTo(
                env.economy().balanceDecimalSync("jok")));

        TransactionResult small = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("50000"))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER_TAX)
                .reason("player.pay")
                .idempotencyKey("pay:jok:alice:3")
                .build());
        assertTrue(small.ok(), small.error());
        assertFalse(small.taxCharged());
        assertEquals(0, new BigDecimal("50000").compareTo(
                env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("50000").compareTo(
                env.economy().balanceDecimalSync("alice")));
        env.db().close();
    }

    @Test
    void taiXiuTaxesOnlyNetProfit(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        // Nguoi thang cuoc 1.000.000, payout gop 2.000.000 -> loi nhuan rong 1.000.000
        TaxResult win = env.taxes().calculate(new TaxContext(TaxCategory.TX_TAX,
                new BigDecimal("1000000"), 1, AccountRef.playerWallet("jok"),
                AccountRef.serverTreasury(), TransactionType.TAX_TRANSACTION, "jok",
                java.util.Map.of("income_source", IncomeSource.TX_WIN)));
        assertEquals(0, new BigDecimal("5000").compareTo(win.taxAmount()),
                "0,5% tren loi nhuan rong 1.000.000");
        // Nguoi thua: khong co loi nhuan -> khong tinh thue
        TaxResult lose = env.taxes().calculate(new TaxContext(TaxCategory.TX_TAX,
                BigDecimal.ZERO, 1, AccountRef.playerWallet("jok"),
                AccountRef.serverTreasury(), TransactionType.TAX_TRANSACTION, "jok",
                java.util.Map.of("income_source", IncomeSource.TX_WIN)));
        assertFalse(lose.applied());
        env.db().close();
    }
}
