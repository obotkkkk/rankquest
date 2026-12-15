package com.rankquest.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Định dạng Point chính xác, dùng dấu phẩy khi nhập tiếng Việt. */
public final class PointAmount {
    private PointAmount() {
    }

    public static BigDecimal parse(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Số Point trống.");
        }
        String normalized = raw.trim().replace(" ", "").replace("_", "").replace(',', '.');
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Số Point trống.");
        }
        try {
            BigDecimal value = new BigDecimal(normalized);
            if (value.signum() < 0) {
                throw new IllegalArgumentException("Số Point không được âm.");
            }
            return value.setScale(Math.max(value.scale(), 0), RoundingMode.UNNECESSARY).stripTrailingZeros();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Số Point không hợp lệ.");
        }
    }

    public static String format(BigDecimal value) {
        if (value == null) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    public static BigDecimal normalize(BigDecimal value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Số Point không được âm.");
        }
        return value.stripTrailingZeros();
    }
}
