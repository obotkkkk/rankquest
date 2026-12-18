package com.rankquest.api.tax;

/** Ben chiu thue. */
public enum TaxSide {
    /** Nguoi gui tra them thue (mua hang: gia + thue). */
    PAYER,
    /** Nguoi nhan bi tru thue (ban hang: gia - thue). */
    RECEIVER,
    /** Khong thu thue trong giao dich nay. */
    NONE;

    public static TaxSide parse(String raw) {
        if (raw == null) {
            return PAYER;
        }
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "receiver", "target", "seller" -> RECEIVER;
            case "none", "off" -> NONE;
            default -> PAYER;
        };
    }
}
