package com.rankquest.api.tax;

/** Cach tinh thue. */
public enum TaxMode {
    /** Thue theo phan tram (rate). */
    PERCENTAGE,
    /** Thue co dinh tren moi giao dich hoac moi vat pham. */
    FIXED;

    public static TaxMode parse(String raw) {
        if (raw == null) {
            return PERCENTAGE;
        }
        return "fixed".equalsIgnoreCase(raw.trim()) ? FIXED : PERCENTAGE;
    }
}
