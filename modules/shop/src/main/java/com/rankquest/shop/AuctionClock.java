package com.rankquest.shop;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Monotonic uptime accumulator; process uptime is combined with persisted seconds. */
public final class AuctionClock implements LongSupplier {
    private final AtomicLong persistedSeconds;
    private final long processStartNano = System.nanoTime();

    public AuctionClock(long persistedSeconds) {
        this.persistedSeconds = new AtomicLong(Math.max(0L, persistedSeconds));
    }

    public long getAsLong() {
        long processSeconds = (System.nanoTime() - processStartNano) / 1_000_000_000L;
        return persistedSeconds.get() + processSeconds;
    }

    public long persistedSeconds() {
        return persistedSeconds.get();
    }

    public void setPersistedSeconds(long value) {
        persistedSeconds.set(Math.max(0L, value));
    }
}
