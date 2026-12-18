package com.rankquest.veso;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Luat choi thuan (khong dung Minecraft, khong dung DB) de test de dang:
 * so khop kieu multiset (thu tu khong quan trong), tinh thuong theo bac va bitmask 7 o.
 */
public final class VesoMath {

    /** Tien thuong mac dinh theo so o trung khop (0..7), toi da 2.000.000 Point. */
    public static final long[] DEFAULT_REWARDS =
            {0L, 10L, 30L, 200L, 2_000L, 25_000L, 250_000L, 2_000_000L};

    /** Tran thuong tuyet doi (Point) cho o 7/7. */
    public static final long MAX_REWARD = 2_000_000L;

    private VesoMath() {
    }

    /** Ghep 7 item thanh chuoi luu DB: "minecraft:a|minecraft:b|...". */
    public static String join(String[] items) {
        if (items == null || items.length == 0) {
            return "";
        }
        return String.join("|", items);
    }

    /** Doc chuoi luu DB thanh mang item, bo qua phan tu rong. */
    public static String[] split(String text) {
        if (text == null || text.isBlank()) {
            return new String[0];
        }
        return Arrays.stream(text.split("\\|"))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .toArray(String[]::new);
    }

    /**
     * So o trung khop theo multiset: dem so lan xuat hien tung item o ve va o day muc tieu
     * roi lay min, nho vay trung lap duoc tinh dung va khong bi dem hai lan.
     */
    public static int matches(String[] ticketItems, String[] targetItems) {
        if (ticketItems == null || targetItems == null) {
            return 0;
        }
        Map<String, Integer> wanted = new HashMap<>();
        for (String item : targetItems) {
            if (item == null || item.isBlank()) {
                continue;
            }
            wanted.merge(item, 1, Integer::sum);
        }
        int hits = 0;
        for (String item : ticketItems) {
            if (item == null || item.isBlank()) {
                continue;
            }
            Integer left = wanted.get(item);
            if (left != null && left > 0) {
                hits++;
                wanted.put(item, left - 1);
            }
        }
        return hits;
    }

    /** Tien thuong theo bac 0..7, gioi han trong bang cau hinh va tran {@link #MAX_REWARD}. */
    public static long reward(long[] table, int matches) {
        long[] tiers = (table == null || table.length < 8) ? DEFAULT_REWARDS : table;
        int index = Math.max(0, Math.min(tiers.length - 1, matches));
        long value = tiers[index];
        if (value < 0) {
            return 0;
        }
        return Math.min(value, MAX_REWARD);
    }

    /** Bit da cao cho o nay chua (dung cho revealed_mask). */
    public static int reveal(int mask, int slot) {
        if (slot < 0 || slot >= VesoItems.SLOTS) {
            return mask;
        }
        return mask | (1 << slot);
    }

    public static boolean isRevealed(int mask, int slot) {
        return slot >= 0 && slot < VesoItems.SLOTS && (mask & (1 << slot)) != 0;
    }

    /** Toan bo 7 o da cao. */
    public static int fullMask() {
        return (1 << VesoItems.SLOTS) - 1;
    }

    public static int revealedCount(int mask) {
        return Integer.bitCount(mask & fullMask());
    }

    public static boolean allRevealed(int mask) {
        return (mask & fullMask()) == fullMask();
    }
}
