package com.rankquest.util;

import java.util.Locale;

/**
 * Khoa nguoi choi = ten chuan hoa (offline-mode, khong dung UUID).
 * Xem SPEC.md muc 3 / luat I13.
 */
public final class NameKey {

    private NameKey() {
    }

    /** trim + lowercase(Locale.ROOT). Tra ve "" neu null/rong. */
    public static String of(String rawName) {
        if (rawName == null) {
            return "";
        }
        return rawName.trim().toLowerCase(Locale.ROOT);
    }

    public static boolean isValid(String rawName) {
        return !of(rawName).isEmpty();
    }

    /** So sanh khong phan biet hoa/thuong. */
    public static boolean same(String a, String b) {
        return of(a).equals(of(b));
    }
}
