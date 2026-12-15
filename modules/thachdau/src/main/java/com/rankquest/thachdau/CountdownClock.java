package com.rankquest.thachdau;

import java.util.HashMap;
import java.util.Map;

/**
 * Dong ho dem nguoc don dieu cho thanh bossbar: neo mot lan theo nanoTime,
 * moi lan chi tinh lai tu moc neo nen khong bi nhay khi dong ho he thong doi.
 */
public final class CountdownClock {

    /** Mot moc neo cho mot tran. */
    public static final class Anchor {
        private final long remainingMillis;
        private final long nanoTime;

        private Anchor(long remainingMillis, long nanoTime) {
            this.remainingMillis = remainingMillis;
            this.nanoTime = nanoTime;
        }
    }

    private final Map<Long, Anchor> anchors = new HashMap<>();
    private final java.util.function.LongSupplier nanoTime;
    private final java.util.function.LongSupplier epochMillis;

    public CountdownClock(java.util.function.LongSupplier nanoTime,
                          java.util.function.LongSupplier epochMillis) {
        this.nanoTime = nanoTime;
        this.epochMillis = epochMillis;
    }

    /** Neo tran lan dau (hoac neo lai khi endsAt doi). */
    public void anchor(long duelId, long endsAt) {
        long remaining = Math.max(0L, endsAt - epochMillis.getAsLong());
        anchors.put(duelId, new Anchor(remaining, nanoTime.getAsLong()));
    }

    /** So giay con lai (lam tron len), 0 khi het gio hoac chua neo. */
    public long secondsLeft(long duelId) {
        Anchor anchor = anchors.get(duelId);
        if (anchor == null) {
            return 0;
        }
        long elapsed = (nanoTime.getAsLong() - anchor.nanoTime) / 1_000_000L;
        long remaining = anchor.remainingMillis - elapsed;
        if (remaining <= 0) {
            return 0;
        }
        return (remaining + 999) / 1000;
    }

    public void forget(long duelId) {
        anchors.remove(duelId);
    }

    public void clear() {
        anchors.clear();
    }

    public int tracked() {
        return anchors.size();
    }
}
