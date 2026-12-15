package com.rankquest.thachdau;

import com.rankquest.util.NameKey;

/**
 * Khoa idempotency cua module: luon chua id tran + ten nguoi choi da chuan hoa NameKey.
 * Vi du: "thachdau:stake:12:notch".
 */
public final class DuelKeys {

    public static final String REASON_STAKE = "thachdau.stake";
    public static final String REASON_REFUND = "thachdau.refund";
    public static final String REASON_PRIZE = "thachdau.prize";

    private DuelKeys() {
    }

    public static String stake(long duelId, String player) {
        return key("stake", duelId, player);
    }

    public static String refund(long duelId, String player) {
        return key("refund", duelId, player);
    }

    public static String prize(long duelId, String player) {
        return key("prize", duelId, player);
    }

    private static String key(String action, long duelId, String player) {
        String nameKey = NameKey.of(player);
        if (nameKey.isEmpty()) {
            throw new IllegalArgumentException("Ten nguoi choi khong hop le cho khoa idempotency");
        }
        return "thachdau:" + action + ":" + duelId + ":" + nameKey;
    }
}
