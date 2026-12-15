package com.rankquest.shop;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AuctionEngineTest {
    @Test void listingLimitAndSelfPurchaseRules() {
        AuctionEngine engine=new AuctionEngine(() -> 100L);
        assertTrue(engine.validListing("Alice","Bob","open",4));
        assertFalse(engine.validListing("Alice","Alice","open",4));
        assertFalse(engine.validListing("Alice","Bob","open",5));
    }

    @Test void expiryUsesUptimeSevenDays() {
        AtomicLong uptime=new AtomicLong(10);
        AuctionEngine engine=new AuctionEngine(uptime::get);
        long expires=engine.expiresAt();
        assertEquals(604810L,expires);
        uptime.set(expires-1);
        assertFalse(engine.expired(expires));
        uptime.set(expires);
        assertTrue(engine.expired(expires));
    }

    @Test void taxIsFivePercentAndNetIsImmediate() {
        AuctionEngine engine=new AuctionEngine(() -> 0L);
        assertEquals(new BigDecimal("5.00"),engine.tax(new BigDecimal("100")));
        assertEquals(new BigDecimal("95.00"),engine.net(new BigDecimal("100")));
    }

    @Test void doubleClickKeyIsStableAndListingIdUnique() {
        AuctionEngine engine=new AuctionEngine(() -> 0L);
        assertEquals("auction-purchase:ah-1:Bob",engine.purchaseKey("ah-1","Bob"));
        assertNotEquals(engine.newListingId(),engine.newListingId());
    }
}
