package com.rankquest.truyna;

/**
 * Mot phien truy na (doc tu bang truyna_state).
 * Moc thoi gian tinh bang mili-giay (System.currentTimeMillis()).
 */
public record TruynaState(long id,
                          String sessionId,
                          String target,
                          int reward,
                          TruynaStatus status,
                          long startedAt,
                          long expiresAt,
                          String claimedBy,
                          long claimedAt) {

    public TruynaState withStatus(TruynaStatus newStatus) {
        return new TruynaState(id, sessionId, target, reward, newStatus, startedAt, expiresAt,
                claimedBy, claimedAt);
    }

    /** Dang ACTIVE va con trong han. */
    public boolean isActive(long nowMs) {
        return status == TruynaStatus.ACTIVE && nowMs < expiresAt;
    }

    /** Thoi gian con lai (ms, khong am). */
    public long remainingMs(long nowMs) {
        return Math.max(0L, expiresAt - nowMs);
    }
}
