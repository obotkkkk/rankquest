package com.rankquest.truyna;

/** Trang thai cua mot phien truy na. */
public enum TruynaStatus {
    /** Dang co muc tieu, con han. */
    ACTIVE,
    /** Da co nguoi ha guc duoc muc tieu. */
    CLAIMED,
    /** Het han ma khong ai san duoc. */
    EXPIRED;

    public static TruynaStatus parse(String raw) {
        if (raw == null) {
            return EXPIRED;
        }
        try {
            return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return EXPIRED;
        }
    }
}
