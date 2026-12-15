package com.rankquest.shop;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BountyEngineTest {
    @Test
    void expiryUsesUptimeAndTaxIsSixPercent() {
        AtomicLong uptime = new AtomicLong(100);
        BountyEngine engine = new BountyEngine(uptime::get);
        assertEquals(43_300L, engine.expiresAt());
        assertFalse(engine.expired(43_300L));
        uptime.set(43_300L);
        assertTrue(engine.expired(43_300L));
        assertEquals(new BigDecimal("6.00"), engine.tax(new BigDecimal("100")));
        assertEquals(new BigDecimal("94.00"), engine.net(new BigDecimal("100")));
    }

    @Test
    void creatorCannotTargetSelfAndIdsAreUnique() {
        BountyEngine engine = new BountyEngine(() -> 0);
        assertFalse(engine.valid("Jok", "jOk"));
        assertTrue(engine.valid("Jok", "Steve"));
        assertFalse(engine.newBountyId().equals(engine.newBountyId()));
    }
}
