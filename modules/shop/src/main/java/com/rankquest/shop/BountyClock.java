package com.rankquest.shop;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Persisted uptime plus monotonic process uptime for Kill Bounty expiry. */
public final class BountyClock implements LongSupplier {
    private final AtomicLong persistedSeconds;
    private final long processStartNano = System.nanoTime();

    public BountyClock(long persistedSeconds) {
        this.persistedSeconds = new AtomicLong(Math.max(0L, persistedSeconds));
    }

    @Override
    public long getAsLong() {
        long processSeconds = (System.nanoTime() - processStartNano) / 1_000_000_000L;
        return persistedSeconds.get() + processSeconds;
    }

    public void setPersistedSeconds(long value) {
        persistedSeconds.set(Math.max(0L, value));
    }
}
