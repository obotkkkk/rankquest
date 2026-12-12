package com.rankquest.top;

/** Rut gon so cho bang xep hang: 1000 -> 1k, 1500000 -> 1.5M. */
public final class TopFormat {

    private TopFormat() {
    }

    public static String shortNumber(long value) {
        if (value >= 1_000_000_000L) {
            return trim(value / 1_000_000_000.0) + "B";
        }
        if (value >= 1_000_000L) {
            return trim(value / 1_000_000.0) + "M";
        }
        if (value >= 1_000L) {
            return trim(value / 1_000.0) + "k";
        }
        return String.valueOf(value);
    }

    private static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.1f", v);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
