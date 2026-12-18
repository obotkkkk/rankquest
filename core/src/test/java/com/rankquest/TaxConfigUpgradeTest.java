package com.rankquest;

import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.tax.TaxConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nang cap tax.json cu (v1) len muc thue chuan 0,5% va giu gia tri admin da dat. */
class TaxConfigUpgradeTest {

    private static final String V1 = """
            {
              "version": 1,
              "enabled": false,
              "rounding": "HALF_UP",
              "currency": {"id": "point", "name": "Point", "decimals": 2},
              "defaults": {
                "shop_buy": {"enabled": true, "mode": "percentage", "rate": 3.0, "fixed": "0",
                             "min_tax": "0", "max_tax": "0", "per_item": false, "tax_side": "payer"},
                "shop_sell": {"enabled": true, "mode": "percentage", "rate": 1.0, "fixed": "0",
                              "min_tax": "0", "max_tax": "0", "per_item": false, "tax_side": "receiver"},
                "auction": {"enabled": true, "mode": "percentage", "rate": 5.0, "fixed": "0",
                            "min_tax": "0", "max_tax": "0", "per_item": false, "tax_side": "receiver"}
              },
              "exemptions": {"permissions": ["rankquest.tax.exempt"], "players": []}
            }
            """;

    @Test
    void v1FileIsUpgradedToStandardRates(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("tax.json");
        Files.writeString(file, V1, StandardCharsets.UTF_8);

        TaxConfig config = TaxConfig.load(dir);

        assertEquals(TaxConfig.CONFIG_VERSION, config.version);
        assertTrue(config.enabled, "nang cap phai bat thue");
        TaxPolicy buy = config.policy(TaxCategory.SHOP_BUY_TAX);
        assertEquals(0, new BigDecimal("0.5").compareTo(buy.rate()), "Shop mua 0,5%");
        assertEquals(0, new BigDecimal("0.5").compareTo(
                config.policy(TaxCategory.SHOP_SELL_TAX).rate()), "Shop ban 0,5%");
        TaxPolicy tx = config.policy(TaxCategory.TX_TAX);
        assertTrue(tx.enabled());
        assertEquals(0, new BigDecimal("0.5").compareTo(tx.rate()), "Tai Xiu 0,5%");
        TaxPolicy transfer = config.policy(TaxCategory.TRANSFER_TAX);
        assertTrue(transfer.enabled());
        assertEquals(0, new BigDecimal("500000").compareTo(transfer.minimumAmount()),
                "/pay chi thue tu 500.000");
        assertTrue(config.policy(TaxCategory.LOTTERY_TAX).enabled());

        // File tren dia duoc ghi lai phien ban moi
        String written = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(written.contains("\"version\": " + TaxConfig.CONFIG_VERSION));
    }

    @Test
    void v2FileAlsoGetsStandardRatesAndEnabled(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("tax.json");
        Files.writeString(file, V1.replace("\"version\": 1,", "\"version\": 2,"),
                StandardCharsets.UTF_8);
        TaxConfig config = TaxConfig.load(dir);
        assertEquals(TaxConfig.CONFIG_VERSION, config.version);
        assertTrue(config.enabled, "file v2 (tao boi 1.9.0) cung duoc bat thue");
        assertEquals(0, new BigDecimal("0.5").compareTo(
                config.policy(TaxCategory.SHOP_BUY_TAX).rate()));
        assertEquals(0, new BigDecimal("500000").compareTo(
                config.policy(TaxCategory.TRANSFER_TAX).minimumAmount()));
    }

    @Test
    void adminValuesSurviveUpgrade(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("tax.json");
        Files.writeString(file, V1.replace("\"rate\": 3.0", "\"rate\": 2.5"), StandardCharsets.UTF_8);
        TaxConfig config = TaxConfig.load(dir);
        // Shop buy nam trong nhom muc thue chuan -> ap 0,5% (chinh sach moi).
        assertEquals(0, new BigDecimal("0.5").compareTo(
                config.policy(TaxCategory.SHOP_BUY_TAX).rate()));
        // auction_fee (phi dich vu) do admin dat 5% van giu nguyen.
        assertEquals(0, new BigDecimal("5.0").compareTo(
                config.policy(TaxCategory.AUCTION_FEE).rate()));
    }

    @Test
    void currentVersionFileIsNotTouched(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("tax.json"),
                Files.readString(Path.of("src/main/resources/rankquest/tax.json")),
                StandardCharsets.UTF_8);
        TaxConfig config = TaxConfig.load(dir);
        assertEquals(TaxConfig.CONFIG_VERSION, config.version);
        assertEquals(0, new BigDecimal("0.5").compareTo(
                config.policy(TaxCategory.SHOP_BUY_TAX).rate()));
        assertEquals(3, config.income_tax.interval_days);
        assertEquals(4, config.income_tax.brackets.size());
    }
}
