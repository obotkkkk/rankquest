package com.rankquest.cosmetic;

import java.util.List;

/**
 * Danh sach skin RankQuest. ID phai trung khop voi resource pack (cosmetics.json).
 * - KIEM: item_model = rankquest:<id>
 * - GIAP: item_model = rankquest:<id> (icon) + equippable.asset_id = rankquest:<set>
 */
public final class SkinCatalog {

    public enum SkinType {
        KIEM("Skin kiếm"),
        GIAP("Skin giáp");

        private final String label;

        SkinType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** piece = null voi kiem. */
    public record Skin(String id, String name, SkinType type, String item, String set, String piece) {

        public String giveCommand() {
            if (type == SkinType.KIEM) {
                return "/give @s " + item + "[minecraft:item_model=\"rankquest:" + id + "\"]";
            }
            return "/give @s " + item
                    + "[minecraft:item_model=\"rankquest:" + id + "\","
                    + "minecraft:equippable={asset_id:\"rankquest:" + set + "\"}]";
        }
    }

    private static final String NS = "rankquest";

    private SkinCatalog() {
    }

    public static List<Skin> all() {
        return List.of(
                // ---- 8 skin kiếm ----
                new Skin("ma_kiem", "Ma Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("hac_kiem", "Hắc Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("kim_kiem", "Kim Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("bang_kiem", "Băng Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("hoa_kiem", "Hỏa Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("loi_kiem", "Lôi Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("thien_kiem", "Thiên Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),
                new Skin("huyet_kiem", "Huyết Kiếm", SkinType.KIEM, "minecraft:netherite_sword", null, null),

                // ---- bộ Thiên Sứ ----
                new Skin("thien_su_helmet", "Thiên Sứ - Mũ", SkinType.GIAP,
                        "minecraft:netherite_helmet", "thien_su", "helmet"),
                new Skin("thien_su_chestplate", "Thiên Sứ - Giáp ngực", SkinType.GIAP,
                        "minecraft:netherite_chestplate", "thien_su", "chestplate"),
                new Skin("thien_su_leggings", "Thiên Sứ - Quần", SkinType.GIAP,
                        "minecraft:netherite_leggings", "thien_su", "leggings"),
                new Skin("thien_su_boots", "Thiên Sứ - Giày", SkinType.GIAP,
                        "minecraft:netherite_boots", "thien_su", "boots"),

                // ---- bộ Vinh Quang ----
                new Skin("vinh_quang_helmet", "Vinh Quang - Mũ", SkinType.GIAP,
                        "minecraft:netherite_helmet", "vinh_quang", "helmet"),
                new Skin("vinh_quang_chestplate", "Vinh Quang - Giáp ngực", SkinType.GIAP,
                        "minecraft:netherite_chestplate", "vinh_quang", "chestplate"),
                new Skin("vinh_quang_leggings", "Vinh Quang - Quần", SkinType.GIAP,
                        "minecraft:netherite_leggings", "vinh_quang", "leggings"),
                new Skin("vinh_quang_boots", "Vinh Quang - Giày", SkinType.GIAP,
                        "minecraft:netherite_boots", "vinh_quang", "boots")
        );
    }

    public static Skin byId(String id) {
        if (id == null) {
            return null;
        }
        String key = id.trim().toLowerCase(java.util.Locale.ROOT);
        for (Skin s : all()) {
            if (s.id().equals(key)) {
                return s;
            }
        }
        return null;
    }

    public static List<String> ids() {
        return all().stream().map(Skin::id).toList();
    }

    public static String namespace() {
        return NS;
    }
}
