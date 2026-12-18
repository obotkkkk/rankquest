package com.rankquest;

import com.rankquest.api.tax.RoutingPolicy;
import com.rankquest.api.tax.TaxBracket;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxModifier;
import com.rankquest.api.tax.TaxModifierProvider;
import com.rankquest.api.tax.TaxModifierService;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test Pet Tax Modifier API + RoutingPolicy:
 * - khong co provider = khong giam thue, khong loi
 * - chi pet active / modifier con hieu luc moi duoc giam
 * - giam theo SO THUE (khong phai thue suat), co tran tong, khong am
 * - routing chi tinh tren thue THUC THU
 */
class PetTaxModifierTest {

    private static final UUID JOK = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static TaxConfig baseConfig() {
        TaxConfig config = new TaxConfig();
        config.enabled = true;
        config.defaults.clear();
        config.defaults.put(TaxCategory.SHOP_BUY_TAX,
                new TaxConfig.Rule(true, "percentage", 5.0, "0", "0", "0", false, "payer"));
        config.defaults.put(TaxCategory.INCOME_TAX,
                new TaxConfig.Rule(true, "progressive", 0.0, "0", "0", "0", false, "receiver",
                        "0"));
        config.pet_tax.enabled = true;
        config.pet_tax.maximum_reduction = 50.0;
        config.pet_tax.require_active_pet = true;
        config.normalize();
        return config;
    }

    private static TaxManager manager(Path dir, TaxConfig config) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        TaxManager taxes = new TaxManager(db, new SimpleEventBus(), config);
        // Core that: name -> UUID (dung cho provider theo UUID cua Pet).
        taxes.setPlayerIdResolver(name -> JOK);
        return taxes;
    }

    private static TaxResult buyTax(TaxManager taxes, String player) {
        return taxes.calculate(new TaxContext(TaxCategory.SHOP_BUY_TAX, new BigDecimal("2000000"),
                1, null, null, "shop_buy", player, java.util.Map.of()));
    }

    @Test
    void noProviderMeansNoReductionButTaxStillWorks(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        assertEquals(0, taxes.modifiers().providerIds().size());
        TaxResult result = buyTax(taxes, "jok");
        assertTrue(result.applied());
        assertEquals(0, new BigDecimal("100000").compareTo(result.taxAmount()),
                "5% cua 2.000.000 = 100.000");
        assertFalse(result.reduced());
        assertEquals(0, taxes.modifiers().maximumReduction().compareTo(new BigDecimal("0.50")));
    }

    @Test
    void inactivePetGivesNoReduction(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:wolf:bite", "wolf-1", TaxCategory.SHOP_BUY_TAX, 0.2, true))));
        // chua co pet active -> modifier requireActivePet bi loai
        TaxResult result = buyTax(taxes, "jok");
        assertEquals(0, new BigDecimal("100000").compareTo(result.taxAmount()));

        // pet active -> giam 20% so thue
        taxes.modifierManager().setActivePetResolver(uuid -> "wolf-1");
        TaxResult reduced = buyTax(taxes, "jok");
        assertEquals(0, new BigDecimal("80000").compareTo(reduced.taxAmount()),
                "giam 20% tren so thue 100.000 -> con 80.000");
        assertEquals(0, new BigDecimal("20000").compareTo(reduced.reductionAmount()));
        assertEquals(List.of("pet:wolf:bite"), reduced.modifierSources());
    }

    @Test
    void reductionIsOnTaxAmountNotRate(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:a", "pet-a", TaxCategory.SHOP_BUY_TAX, 0.20, true))));
        taxes.modifierManager().setActivePetResolver(uuid -> "pet-a");
        TaxResult result = buyTax(taxes, "jok");
        // Neu hieu sai la giam 20 diem phan tram thue suat -> thue 0.
        assertEquals(0, new BigDecimal("80000").compareTo(result.taxAmount()));
        assertEquals(0, new BigDecimal("5").compareTo(
                taxes.policy(TaxCategory.SHOP_BUY_TAX).rate()),
                "thue suat goc khong doi, chi so thue duoc giam");
    }

    @Test
    void multiplePetsAreCappedAtConfiguredLimit(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        List<TaxModifier> many = new ArrayList<>();
        many.add(modifier("pet:a", "pet-a", TaxCategory.SHOP_BUY_TAX, 0.20, true));
        many.add(modifier("pet:b", "pet-b", TaxCategory.SHOP_BUY_TAX, 0.20, true));
        many.add(modifier("pet:c", "pet-c", TaxCategory.SHOP_BUY_TAX, 0.20, true));
        many.add(modifier("pet:d", "pet-d", TaxCategory.SHOP_BUY_TAX, 0.20, true));
        taxes.registerModifierProvider("pets", provider(JOK, many));
        taxes.modifierManager().setActivePetResolver(uuid -> "pet-a");
        taxes.modifierManager().setRequireActivePet(false, "test");

        TaxResult result = buyTax(taxes, "jok");
        assertEquals(0, new BigDecimal("0.50").compareTo(
                        taxes.modifiers().maximumReduction()));
        assertEquals(0, new BigDecimal("50000").compareTo(result.taxAmount()),
                "tong giam bi chan o 50% -> 100.000 con 50.000");
        assertEquals(0, new BigDecimal("0.50").compareTo(
                taxes.modifiers().reductionFor(JOK, "jok", TaxCategory.SHOP_BUY_TAX,
                        new BigDecimal("100000")).percent()));
    }

    @Test
    void disablingModifierSystemKeepsFullTax(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:a", "pet-a", TaxCategory.SHOP_BUY_TAX, 0.50, true))));
        taxes.modifierManager().setRequireActivePet(false, "test");
        taxes.modifierManager().setEnabled(false, "test");
        assertEquals(0, new BigDecimal("100000").compareTo(buyTax(taxes, "jok").taxAmount()));
        taxes.modifierManager().setEnabled(true, "test");
        assertEquals(0, new BigDecimal("50000").compareTo(buyTax(taxes, "jok").taxAmount()));
    }

    @Test
    void modifierOnlyAppliesToItsOwnCategory(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:tx", "pet-a", TaxCategory.TX_TAX, 0.50, true))));
        taxes.modifierManager().setRequireActivePet(false, "test");
        // modifier cho TX khong duoc giam thue Shop
        assertEquals(0, new BigDecimal("100000").compareTo(buyTax(taxes, "jok").taxAmount()));
    }

    @Test
    void feesAreNeverReduced(@TempDir Path dir) {
        TaxConfig config = baseConfig();
        config.defaults.put(TaxCategory.AUCTION_FEE,
                new TaxConfig.Rule(true, "percentage", 5.0, "0", "0", "0", false, "receiver"));
        TaxManager taxes = manager(dir, config);
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:all", "pet-a", TaxCategory.AUCTION_FEE, 0.50, true))));
        taxes.modifierManager().setRequireActivePet(false, "test");
        TaxResult fee = taxes.calculate(new TaxContext(TaxCategory.AUCTION_FEE,
                new BigDecimal("100000"), 1, null, null, "auction", "jok", java.util.Map.of()));
        assertFalse(fee.reduced(), "phi dich vu khong duoc Pet giam");
        assertEquals(0, new BigDecimal("5000").compareTo(fee.taxAmount()));
    }

    @Test
    void brokenProviderIsSkippedSafely(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("hong", new TaxModifierProvider() {
            @Override
            public String providerId() {
                return "hong";
            }

            @Override
            public Collection<TaxModifier> getModifiers(UUID playerId) {
                throw new IllegalStateException("provider hong");
            }
        });
        TaxResult result = buyTax(taxes, "jok");
        assertTrue(result.applied());
        assertEquals(0, new BigDecimal("100000").compareTo(result.taxAmount()),
                "provider loi khong lam hong thue");
    }

    @Test
    void invalidPercentIsRejectedByModifier(@TempDir Path dir) {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new TaxModifier("bad", TaxCategory.SHOP_BUY_TAX, new BigDecimal("1.5"), 0, "pet",
                        true, null, false));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                new TaxModifier("bad", TaxCategory.SHOP_BUY_TAX, new BigDecimal("-0.1"), 0, "pet",
                        true, null, false));
        assertTrue(dir.toFile().exists());
    }

    @Test
    void incomeTaxUsesProgressiveBrackets(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        assertEquals(List.of(TaxBracket.of(500_000, 0.0), TaxBracket.of(1_000_000, 5.0),
                        TaxBracket.of(2_500_000, 12.0),
                        new TaxBracket(null, BigDecimal.valueOf(18.0))),
                taxes.incomeBrackets());
        // 2.000.000: 500k x 0% + 500k x 5% + 1.000k x 12% = 145.000
        TaxResult tax = taxes.calculate(new TaxContext(TaxCategory.INCOME_TAX,
                new BigDecimal("2000000"), 1, null, null, "tax", "jok", java.util.Map.of()));
        assertEquals(0, new BigDecimal("145000").compareTo(tax.taxAmount()), tax.toString());
        // 3.000.000: 500k x 0% + 500k x 5% (25.000) + 1.500k x 12% (180.000)
        //            + 500k x 18% (90.000) = 295.000
        assertEquals(0, new BigDecimal("295000").compareTo(taxes.calculate(new TaxContext(
                TaxCategory.INCOME_TAX, new BigDecimal("3000000"), 1, null, null, "tax", "jok",
                java.util.Map.of())).taxAmount()));
        // 400.000: duoi bac dau -> 0
        assertEquals(0, BigDecimal.ZERO.compareTo(taxes.calculate(new TaxContext(
                TaxCategory.INCOME_TAX, new BigDecimal("400000"), 1, null, null, "tax", "jok",
                java.util.Map.of())).taxAmount()));
    }

    @Test
    void routingSplitsOnlyTheFinalTax(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        taxes.registerModifierProvider("pet", provider(JOK, List.of(
                modifier("pet:a", "pet-a", TaxCategory.SHOP_BUY_TAX, 0.20, true))));
        taxes.modifierManager().setActivePetResolver(uuid -> "pet-a");
        RoutingPolicy routing = taxes.routing();
        assertEquals(0, new BigDecimal("0.70").compareTo(routing.serverBankShare()));
        assertEquals(0, new BigDecimal("0.30").compareTo(routing.burnShare()));

        TaxResult result = buyTax(taxes, "jok");
        var routed = routing.route(result.category(), result.taxAmount());
        assertEquals(0, new BigDecimal("80000").compareTo(routed.finalTax()));
        assertEquals(0, new BigDecimal("56000").compareTo(routed.serverBank()));
        assertEquals(0, new BigDecimal("24000").compareTo(routed.burn()));
        assertTrue(routed.balanced(), "tong phan bo = thue thuc thu");

        routing.setShares(new BigDecimal("100"), BigDecimal.ZERO, "test");
        var allBank = routing.route(result.category(), result.taxAmount());
        assertEquals(0, allBank.finalTax().compareTo(allBank.serverBank()));
        assertEquals(0, BigDecimal.ZERO.compareTo(allBank.burn()));
    }

    @Test
    void routingSharesMustSumTo100(@TempDir Path dir) {
        TaxManager taxes = manager(dir, baseConfig());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> taxes.routing().setShares(new BigDecimal("0.7"), new BigDecimal("0.5"),
                        "test"));
        taxes.routing().setShares(new BigDecimal("0.25"), new BigDecimal("0.75"), "test");
        assertEquals(0, new BigDecimal("0.25").compareTo(taxes.routing().serverBankShare()));
    }

    // ---------------- helper ----------------

    private static TaxModifier modifier(String id, String petId, String category, double percent,
                                        boolean active) {
        return new TaxModifier(id, category, BigDecimal.valueOf(percent), 0, "pet:" + petId,
                active, petId, true);
    }

    private static TaxModifierProvider provider(UUID owner, List<TaxModifier> modifiers) {
        return new TaxModifierProvider() {
            @Override
            public String providerId() {
                return "pet";
            }

            @Override
            public Collection<TaxModifier> getModifiers(UUID playerId) {
                return owner.equals(playerId) ? modifiers : List.of();
            }

            @Override
            public Collection<TaxModifier> getModifiers(String playerName, UUID playerId) {
                return owner.equals(playerId) ? modifiers : List.of();
            }
        };
    }
}
