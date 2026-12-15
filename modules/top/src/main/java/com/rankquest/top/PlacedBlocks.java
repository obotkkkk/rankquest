package com.rankquest.top;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nho cac block do NGUOI CHOI dat de TOP Thợ Mỏ chi tinh block tu nhien.
 *
 * Moi vi tri het han sau 30 phut (du de chan farm dat/pha dat lien tuc).
 */
public final class PlacedBlocks {

    private static final long TTL_MS = 30 * 60 * 1000L;
    /** Tran so vi tri nho (qua nguong thi don sach, tranh phinh RAM). */
    private static final int MAX_ENTRIES = 20_000;
    private static final Map<Long, Long> PLACED = new ConcurrentHashMap<>();

    private PlacedBlocks() {
    }

    public static long key(String dimension, int x, int y, int z) {
        int dimensionKey = dimension == null ? 0 : dimension.hashCode();
        long block = ((long) (x & 0x3FFFFFF) << 38)
                | ((long) (y & 0xFFF) << 26)
                | (long) (z & 0x3FFFFFF);
        return ((long) dimensionKey << 32) ^ block;
    }

    public static void mark(long key) {
        PLACED.put(key, System.currentTimeMillis() + TTL_MS);
    }

    /** true neu block nay do nguoi choi dat (=> khong tinh diem dao). */
    public static boolean isPlaced(long key) {
        Long expiry = PLACED.get(key);
        if (expiry == null) {
            return false;
        }
        if (System.currentTimeMillis() > expiry) {
            PLACED.remove(key);
            return false;
        }
        return true;
    }

    /** Xoa khi block da bi pha (khong giu rac). */
    public static void forget(long key) {
        PLACED.remove(key);
    }

    public static int size() {
        return PLACED.size();
    }

    /** Don cac vi tri da het han / qua tran (goi dinh ky moi phut). */
    public static void purge() {
        if (PLACED.isEmpty()) {
            return;
        }
        if (PLACED.size() > MAX_ENTRIES) {
            PLACED.clear();
            return;
        }
        long now = System.currentTimeMillis();
        PLACED.entrySet().removeIf(e -> now > e.getValue());
    }
}
