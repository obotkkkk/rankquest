package com.rankquest;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxMode;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.api.tax.TaxSide;
import com.rankquest.db.DatabaseManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test TaxService: cau hinh thue, tinh thue, mien thue, dieu chinh luc chay. */
class TaxServiceTest {

    private static TaxConfig configWith(double buyRate, double sellRate, String sideSell) {
        TaxConfig config = new TaxConfig();
        config.enabled = true;
        config.currency.decimals = 2;
        config.rounding = "HALF_UP";
        config.defaults.clear();
        TaxConfig.Rule buy = new TaxConfig.Rule(true, "percentage", buyRate, "0", "0", "0", false, "payer");
        TaxConfig.Rule sell = new TaxConfig.Rule(true, "percentage", sellRate, "0", "0", "0", false, sideSell);
        config.defaults.put(TaxCategory.SHOP_BUY, buy);
        config.defaults.put(TaxCategory.SHOP_SELL, sell);
        config.defaults.put(TaxCategory.TRANSFER, new TaxConfig.Rule(false, "percentage", 0, "0", "0", "0", false, "payer"));
        config.normalize();
        return config;
    }

    private static TaxManager manager(Path dir, TaxConfig config) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        EventBus bus = new SimpleEventBus();
        return new TaxManager(db, bus, config);
    }

    @Test
    void percentageTaxOnBuyAndSellMatchesDocumentedExamples(@TempDir Path dir) {
        TaxManager taxes = manager(dir, configWith(3.0, 1.0, "receiver"));

        // Mua: 1344 + 3% = 1384.32
        TaxResult buy = taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY,
                new BigDecimal("1344"), 1, AccountRef.playerWallet("jok"),
                AccountRef.serverTreasury(), "shop_buy", "jok", java.util.Map.of()));
        assertTrue(buy.applied());
        assertEquals(0, new BigDecimal("40.32").compareTo(buy.taxAmount()));
        assertEquals(0, new BigDecimal("1384.32").compareTo(buy.finalAmount()));
        assertEquals(TaxSide.PAYER, buy.side());

        // Ban: 1300 - 1% = 1287
        TaxResult sell = taxes.calculate(new TaxContext(TaxCategory.SHOP_SELL,
                new BigDecimal("1300"), 1, null, AccountRef.playerWallet("jok"),
                "shop_sell", "jok", java.util.Map.of()));
        assertTrue(sell.applied());
        assertEquals(0, new BigDecimal("13").compareTo(sell.taxAmount()));
        assertEquals(0, new BigDecimal("1287").compareTo(sell.finalAmount()));
        assertEquals(TaxSide.RECEIVER, sell.side());

        // rounding HALF_UP: 1.005 * 3% = 0.03015 -> 0.03
        TaxResult rounded = taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY,
                new BigDecimal("1.005")));
        assertEquals(0, new BigDecimal("0.03").compareTo(rounded.taxAmount()));
    }

    @Test
    void disabledTaxReturnsNoTax(@TempDir Path dir) {
        TaxConfig config = configWith(3.0, 1.0, "receiver");
        config.enabled = false;
        TaxManager taxes = manager(dir, config);
        TaxResult result = taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, BigDecimal.TEN));
        assertFalse(result.applied());
        assertEquals(0, BigDecimal.ZERO.compareTo(result.taxAmount()));

        // bat lai toan cuc qua API
        taxes.setGloballyEnabled(true, "test");
        assertTrue(taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, new BigDecimal("100"))).applied());
    }

    @Test
    void categoryCanBeDisabledIndependently(@TempDir Path dir) {
        TaxManager taxes = manager(dir, configWith(3.0, 1.0, "receiver"));
        taxes.setEnabled(TaxCategory.SHOP_BUY, false, "test");
        assertFalse(taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, BigDecimal.TEN)).applied());
        assertTrue(taxes.calculate(TaxContext.of(TaxCategory.SHOP_SELL, BigDecimal.TEN)).applied());
        assertFalse(taxes.policy(TaxCategory.SHOP_BUY).enabled());
    }

    @Test
    void fixedTaxAndLimitsAndRounding(@TempDir Path dir) {
        TaxConfig config = configWith(0, 0, "receiver");
        config.defaults.put("custom",
                new TaxConfig.Rule(true, "fixed", 0, "7", "0", "0", false, "payer"));
        TaxManager taxes = manager(dir, config);

        TaxResult fixed = taxes.calculate(TaxContext.of("custom", new BigDecimal("100")));
        assertEquals(0, new BigDecimal("7").compareTo(fixed.taxAmount()));
        assertEquals(0, new BigDecimal("107").compareTo(fixed.finalAmount()));

        // min/max (rate 50% de kiem tra ca san va tran)
        taxes.setRate(TaxCategory.SHOP_BUY, new BigDecimal("50"), "test");
        taxes.setLimits(TaxCategory.SHOP_BUY, new BigDecimal("5"), new BigDecimal("20"), "test");
        TaxResult tiny = taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, new BigDecimal("10")));
        assertEquals(0, new BigDecimal("5").compareTo(tiny.taxAmount()));
        TaxResult huge = taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, new BigDecimal("100000")));
        assertEquals(0, new BigDecimal("20").compareTo(huge.taxAmount()));
    }

    @Test
    void perItemTaxChargesEachItem(@TempDir Path dir) {
        TaxConfig config = configWith(0, 0, "receiver");
        config.defaults.put(TaxCategory.SHOP_BUY,
                new TaxConfig.Rule(true, "percentage", 10.0, "0", "0", "0", true, "payer"));
        TaxManager taxes = manager(dir, config);

        TaxResult result = taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY,
                new BigDecimal("30"), 3, null, null, null, "jok", java.util.Map.of()));
        // 30/3 = 10 -> thuế mỗi món 1 -> 3 Point
        assertEquals(0, new BigDecimal("3").compareTo(result.taxAmount()));
    }

    @Test
    void exemptionsForPlayersAndPermissions(@TempDir Path dir) {
        TaxManager taxes = manager(dir, configWith(3.0, 1.0, "receiver"));
        taxes.addExemption("Jok", "test");

        TaxResult exempt = taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY,
                new BigDecimal("100"), 1, AccountRef.playerWallet("jok"), null, null, "jok",
                java.util.Map.of()));
        assertTrue(exempt.exempt());
        assertFalse(exempt.applied());
        assertEquals("player:jok", exempt.exemptionReason());

        // nguoi khac van bi thu
        assertTrue(taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY, new BigDecimal("100"), 1,
                null, null, null, "khac", java.util.Map.of())).applied());

        // permission resolver: chi nguoi co node moi duoc mien
        taxes.addPermissionExemption("rankquest.tax.exempt", "test");
        taxes.setPermissionResolver((player, node) -> node.equals("rankquest.tax.exempt")
                && player.equals("vip"));
        assertTrue(taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY, new BigDecimal("100"), 1,
                null, null, null, "vip", java.util.Map.of())).exempt());
        assertFalse(taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY, new BigDecimal("100"), 1,
                null, null, null, "thuong", java.util.Map.of())).exempt());

        // bo mien thue
        taxes.removeExemption("jok", "test");
        assertTrue(taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY, new BigDecimal("100"), 1,
                null, null, null, "jok", java.util.Map.of())).applied());
    }

    @Test
    void runtimeChangesIncreaseDecreaseSetZeroAndResetPersist(@TempDir Path dir) throws Exception {
        DatabaseManager db1 = new DatabaseManager(dir);
        db1.init();
        TaxManager taxes = new TaxManager(db1, new SimpleEventBus(),
                configWith(3.0, 1.0, "receiver"));

        taxes.increase(TaxCategory.SHOP_BUY, new BigDecimal("2"), "test");
        assertEquals(0, new BigDecimal("5").compareTo(taxes.policy(TaxCategory.SHOP_BUY).rate()));

        taxes.decrease(TaxCategory.SHOP_BUY, new BigDecimal("1.5"), "test");
        assertEquals(0, new BigDecimal("3.5").compareTo(taxes.policy(TaxCategory.SHOP_BUY).rate()));

        taxes.setRate(TaxCategory.SHOP_BUY, BigDecimal.ZERO, "test");
        assertFalse(taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY,
                new BigDecimal("100"))).applied());

        taxes.setMode(TaxCategory.SHOP_BUY, TaxMode.FIXED, "test");
        taxes.setFixed(TaxCategory.SHOP_BUY, new BigDecimal("9"), "test");
        assertEquals(0, new BigDecimal("9").compareTo(
                taxes.calculate(TaxContext.of(TaxCategory.SHOP_BUY, new BigDecimal("100"))).taxAmount()));

        // reset ve mac dinh trong file: 3%
        taxes.reset(TaxCategory.SHOP_BUY, "test");
        assertEquals(TaxMode.PERCENTAGE, taxes.policy(TaxCategory.SHOP_BUY).mode());
        assertEquals(0, new BigDecimal("3").compareTo(taxes.policy(TaxCategory.SHOP_BUY).rate()));

        // thay doi duoc luu DB: manager moi tren cung file phai doc lai
        taxes.setRate(TaxCategory.SHOP_SELL, new BigDecimal("4.5"), "test");
        db1.sync(() -> "barrier"); // cho ghi async xuong dia xong
        DatabaseManager db2 = new DatabaseManager(dir);
        db2.init();
        TaxManager reloaded = new TaxManager(db2, new SimpleEventBus(), configWith(3.0, 1.0, "receiver"));
        assertEquals(0, new BigDecimal("4.5").compareTo(reloaded.policy(TaxCategory.SHOP_SELL).rate()));
        db2.close();
        db1.close();
    }

    @Test
    void customCategoryRegistrationAndInvalidInputs(@TempDir Path dir) {
        TaxManager taxes = manager(dir, configWith(3.0, 1.0, "receiver"));
        String id = taxes.registerCategory("Pet Marketplace", "test");
        assertEquals("pet_marketplace", id);
        assertTrue(taxes.categories().contains(id));
        // mac dinh category moi = tat thue
        assertFalse(taxes.calculate(TaxContext.of(id, BigDecimal.TEN)).applied());
        taxes.setEnabled(id, true, "test");
        taxes.setRate(id, new BigDecimal("2"), "test");
        assertTrue(taxes.calculate(TaxContext.of(id, new BigDecimal("100"))).applied());

        assertThrows(IllegalArgumentException.class,
                () -> taxes.setRate("khong_ton_tai", BigDecimal.ONE, "test"));
        assertThrows(IllegalArgumentException.class,
                () -> taxes.setRate(TaxCategory.SHOP_BUY, new BigDecimal("-1"), "test"));
    }

    @Test
    void taxPolicyRecordValidatesAndBuilds(@TempDir Path dir) {
        TaxPolicy policy = TaxPolicy.disabled()
                .withEnabled(true)
                .withMode(TaxMode.PERCENTAGE)
                .withRate(new BigDecimal("2.5"))
                .withLimits(BigDecimal.ONE, new BigDecimal("99"))
                .withPerItem(true)
                .withSide(TaxSide.PAYER);
        assertTrue(policy.enabled());
        assertEquals(0, new BigDecimal("2.5").compareTo(policy.rate()));
        assertNotNull(policy.mode());
        assertThrows(IllegalArgumentException.class,
                () -> new TaxPolicy(true, TaxMode.PERCENTAGE, new BigDecimal("-1"), BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, false, TaxSide.PAYER));
    }
}
