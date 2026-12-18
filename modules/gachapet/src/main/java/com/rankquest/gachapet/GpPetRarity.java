package com.rankquest.gachapet;

/** Bậc pet riêng của module GachaPet – mở rộng PetRarity của Core để hỗ trợ gacha. */
public enum GpPetRarity {
    COMMON("Thường", "§7"),
    UNCOMMON("Trung Bình", "§a"),
    RARE("Thượng Cổ", "§d");

    private final String displayName;
    private final String color;

    GpPetRarity(String displayName, String color) {
        this.displayName = displayName;
        this.color = color;
    }

    public String displayName() { return displayName; }
    public String color() { return color; }

    /** Parse từ tên enum (case-insensitive). */
    public static GpPetRarity fromString(String raw) {
        if (raw == null || raw.isBlank()) return COMMON;
        try {
            return valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return COMMON;
        }
    }
}
