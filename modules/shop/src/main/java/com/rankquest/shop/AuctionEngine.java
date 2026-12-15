package com.rankquest.shop;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Pure auction rules.  No Minecraft or database dependencies. */
public final class AuctionEngine {
    public static final int LISTING_LIMIT = 5;
    public static final long EXPIRY_SECONDS = 604_800L;
    public static final BigDecimal TAX_RATE = new BigDecimal("0.05");

    private final LongSupplier uptimeSeconds;

    public AuctionEngine(LongSupplier uptimeSeconds) {
        this.uptimeSeconds = Objects.requireNonNull(uptimeSeconds);
    }

    public long nowUptime() {
        return Math.max(0L, uptimeSeconds.getAsLong());
    }

    public long expiresAt() {
        return nowUptime() + EXPIRY_SECONDS;
    }

    public boolean expired(long expiresAt) {
        return nowUptime() >= expiresAt;
    }

    public BigDecimal tax(BigDecimal price) {
        if (price == null) price = BigDecimal.ZERO;
        return price.multiply(TAX_RATE).setScale(2, RoundingMode.DOWN);
    }

    public BigDecimal net(BigDecimal price) {
        if (price == null) return BigDecimal.ZERO;
        return price.subtract(tax(price)).setScale(2, RoundingMode.DOWN);
    }

    public boolean validListing(String seller, String buyer, String status, int activeListings) {
        if (seller == null || seller.isBlank() || status == null) return false;
        if (buyer != null && !buyer.isBlank() && seller.equalsIgnoreCase(buyer)) return false;
        return activeListings < LISTING_LIMIT && "open".equalsIgnoreCase(status);
    }

    public String newListingId() {
        return "ah-" + UUID.randomUUID();
    }

    public String purchaseKey(String listingId, String buyer) {
        return "auction-purchase:" + listingId + ":" + buyer;
    }
}
