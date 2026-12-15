package com.rankquest.thachdau;

/** Cong thuc tien cua tran dau (mot nguon duy nhat, co test). */
public final class DuelMath {

    private DuelMath() {
    }

    /** pool = 2 * amount. */
    public static long pool(long amount) {
        return amount * 2L;
    }

    /** fee = (pool * feePercent + 50) / 100 (lam tron den don vi gan nhat). */
    public static long fee(long pool, int feePercent) {
        int percent = Math.max(0, Math.min(100, feePercent));
        return (pool * percent + 50L) / 100L;
    }

    /** prize = pool - fee. */
    public static long prize(long pool, int feePercent) {
        return pool - fee(pool, feePercent);
    }

    /** Gia tri dung duoc voi API Point cua core (int). */
    public static boolean fitsInt(long value) {
        return value >= 0L && value <= Integer.MAX_VALUE;
    }
}
