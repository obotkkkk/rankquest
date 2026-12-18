package com.rankquest.veso;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/** Tinh "ngay" theo mui gio cua module (mac dinh Asia/Ho_Chi_Minh) va moc reset 00:00. */
public final class VesoTime {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private VesoTime() {
    }

    public static String day(long epochMillis, ZoneId zone) {
        ZoneId used = zone == null ? ZoneId.of("Asia/Ho_Chi_Minh") : zone;
        return ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), used).format(DAY);
    }

    public static String today(ZoneId zone) {
        return day(System.currentTimeMillis(), zone);
    }

    /** So mili giay con lai den 00:00 ke tiep (gio dia phuong cua module). */
    public static long millisUntilNextReset(long nowMillis, ZoneId zone) {
        ZoneId used = zone == null ? ZoneId.of("Asia/Ho_Chi_Minh") : zone;
        ZonedDateTime now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), used);
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(used);
        return Math.max(0L, next.toInstant().toEpochMilli() - nowMillis);
    }

    /** "07:12:33" - chi dung cho thong bao ngan. */
    public static String hms(long millis) {
        long total = Math.max(0L, millis) / 1000L;
        return String.format("%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60);
    }
}
