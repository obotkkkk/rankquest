package com.rankquest.api.tax;

/** Cach tinh thue. */
public enum TaxMode {
    /** Thue theo phan tram (rate). */
    PERCENTAGE,
    /** Thue co dinh tren moi giao dich hoac moi vat pham. */
    FIXED,
    /** Thue luy tien theo tung phan thu nhap (dung cho TNCN). */
    PROGRESSIVE;

    public static TaxMode parse(String raw) {
        if (raw == null) {
            return PERCENTAGE;
        }
        return switch (raw.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "fixed" -> FIXED;
            case "progressive", "luy_tien", "luy_tien_tung_phan" -> PROGRESSIVE;
            default -> PERCENTAGE;
        };
    }
}
