package com.rankquest.truyna;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Tinh toan thoi gian cho chu ky truy na (khong phu thuoc Minecraft -> test duoc). */
public final class TruynaTime {

    public static final long DAY_MS = 24L * 60L * 60L * 1000L;

    private TruynaTime() {
    }

    /** Gio:phut:giay cua mot khoang thoi gian (gio co the vuot 24). */
    public static String hms(long millis) {
        long total = Math.max(0L, millis) / 1000L;
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        return String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    /**
     * Moc thoi gian (ms) cua lan reset ke tiep SAU nowMs theo gio/phut cau hinh.
     * Vi du: now = 10:00, reset 00:00 -> 00:00 ngay mai. now = 00:00 dung -> 00:00 ngay mai.
     */
    public static long nextBoundary(long nowMs, int hour, int minute, ZoneId zone) {
        int h = Math.max(0, Math.min(23, hour));
        int m = Math.max(0, Math.min(59, minute));
        ZoneId z = zone == null ? ZoneId.systemDefault() : zone;
        ZonedDateTime now = Instant.ofEpochMilli(nowMs).atZone(z);
        ZonedDateTime today = now.withHour(h).withMinute(m).withSecond(0).withNano(0);
        if (!today.isAfter(now)) {
            today = today.plusDays(1L);
        }
        return today.toInstant().toEpochMilli();
    }

    /**
     * Han cua mot phien bat dau luc startMs.
     * - fixed: den moc reset ke tiep (vi du 00:00).
     * - interval: dung 24 gio ke tu luc bat dau.
     */
    public static long expiresAt(long startMs, boolean fixed, int hour, int minute, ZoneId zone) {
        return fixed ? nextBoundary(startMs, hour, minute, zone) : startMs + DAY_MS;
    }
}
