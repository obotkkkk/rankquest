package com.rankquest.api.pet;

/** Do hiem cua pet (do module pet quyet dinh cach dung). */
public enum PetRarity {
    COMMON,
    UNCOMMON,
    RARE,
    EPIC,
    LEGENDARY;

    public static PetRarity parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return COMMON;
        }
        try {
            return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return COMMON;
        }
    }
}
