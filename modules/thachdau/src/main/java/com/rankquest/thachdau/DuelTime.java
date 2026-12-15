package com.rankquest.thachdau;

/** Dinh dang thoi gian con lai cho thanh dem nguoc. */
public final class DuelTime {

    private DuelTime() {
    }

    /** Dinh dang mm:ss (duoi 1 gio) hoac h:mm:ss; so am -> 00:00. */
    public static String format(long seconds) {
        long left = Math.max(0L, seconds);
        long hours = left / 3600;
        long minutes = (left % 3600) / 60;
        long secs = left % 60;
        if (hours > 0) {
            return hours + ":" + String.format("%02d", minutes) + ":" + String.format("%02d", secs);
        }
        return String.format("%02d", minutes) + ":" + String.format("%02d", secs);
    }
}
