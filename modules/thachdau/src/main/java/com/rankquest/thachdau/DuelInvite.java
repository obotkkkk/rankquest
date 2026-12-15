package com.rankquest.thachdau;

/**
 * Loi moi thach dau (chi trong RAM, restart la mat).
 * Cac khoa ten da duoc chuan hoa bang NameKey.
 */
public record DuelInvite(String challenger, String challenged, String challengerKey,
                         String challengedKey, long amount, long createdAt, long expiresAt) {

    public long secondsLeft(long now) {
        long left = expiresAt - now;
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    public boolean expired(long now) {
        return now > expiresAt;
    }
}
