package com.rankquest.shop;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongSupplier;

/** Pure Kill Bounty rules. It has no Minecraft or database dependencies. */
public final class BountyEngine {
    public static final long EXPIRY_SECONDS = 43_200L;
    public static final BigDecimal TAX_RATE = new BigDecimal("0.06");

    private final LongSupplier uptimeSeconds;

    public BountyEngine(LongSupplier uptimeSeconds) {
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

    public BigDecimal tax(BigDecimal reward) {
        if (reward == null) reward = BigDecimal.ZERO;
        return reward.multiply(TAX_RATE).setScale(2, RoundingMode.DOWN);
    }

    public BigDecimal net(BigDecimal reward) {
        if (reward == null) reward = BigDecimal.ZERO;
        return reward.subtract(tax(reward)).setScale(2, RoundingMode.DOWN);
    }

    public String newBountyId() {
        return "bounty-" + UUID.randomUUID();
    }

    public boolean valid(String creator, String target) {
        return creator != null && !creator.isBlank()
                && target != null && !target.isBlank()
                && !creator.equalsIgnoreCase(target);
    }
}
