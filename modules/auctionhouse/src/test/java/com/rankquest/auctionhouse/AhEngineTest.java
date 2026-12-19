package com.rankquest.auctionhouse;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class AhEngineTest {

    private AhEngine engine() {
        AhConfig cfg = new AhConfig();
        cfg.normalize();
        return new AhEngine(cfg);
    }

    @Test void parsePriceSupportsKAndMAndComma() {
        assertEquals(new BigDecimal("4200"), AhEngine.parsePrice("4.2k"));
        assertEquals(new BigDecimal("4200"), AhEngine.parsePrice("4,2k"));
        assertEquals(new BigDecimal("1500000"), AhEngine.parsePrice("1.5M"));
        assertEquals(new BigDecimal("250"), AhEngine.parsePrice("250"));
        assertNull(AhEngine.parsePrice("abc"));
        assertNull(AhEngine.parsePrice("-5"));
        assertNull(AhEngine.parsePrice(""));
    }

    @Test void priceRangeEnforced() {
        AhEngine e = engine();
        assertTrue(e.priceInRange(new BigDecimal("100")));
        assertTrue(e.priceInRange(new BigDecimal("50000")));
        assertFalse(e.priceInRange(new BigDecimal("99")));
        assertFalse(e.priceInRange(BigDecimal.ZERO));
        assertFalse(e.priceInRange(null));
    }

    @Test void sellValidationLimitAndPrice() {
        AhEngine e = engine();
        assertEquals(AhEngine.SellError.NONE, e.validateSell(new BigDecimal("100"), 0, 10));
        assertEquals(AhEngine.SellError.LIMIT, e.validateSell(new BigDecimal("100"), 10, 10));
        assertEquals(AhEngine.SellError.BELOW_MIN, e.validateSell(new BigDecimal("50"), 0, 10));
        assertEquals(AhEngine.SellError.ABOVE_MAX, e.validateSell(new BigDecimal("999999999"), 0, 10));
        assertEquals(AhEngine.SellError.BAD_PRICE, e.validateSell(null, 0, 10));
    }

    @Test void listingFeeFixedPlusPercent() {
        AhConfig cfg = new AhConfig();
        cfg.listing_fee = "10";
        cfg.listing_fee_percent = 2.0;
        cfg.normalize();
        AhEngine e = new AhEngine(cfg);
        // 10 + 2% của 1000 = 10 + 20 = 30
        assertEquals(new BigDecimal("30.00"), e.listingFee(new BigDecimal("1000")));
        // giá null -> chỉ phí cố định
        assertEquals(new BigDecimal("10"), e.listingFee(null));
    }

    @Test void idempotencyKeysAreStableAndUnique() {
        assertEquals("ah-buy:ah-1:uuid-2", AhEngine.purchaseKey("ah-1", "uuid-2"));
        assertNotEquals(AhEngine.purchaseKey("ah-1", "u1"), AhEngine.purchaseKey("ah-2", "u1"));
        assertEquals("ah-fee:ah-1", AhEngine.feeKey("ah-1"));
    }
}
