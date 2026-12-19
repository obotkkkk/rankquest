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

    /**
     * Nhap lieu linh hoat cho /pay: ho tro hậu tố K (x1000) và M (x1.000.000).
     * <p>Ví dụ: "50000" = 50.000, "50k" = 50.000, "1m" = 1.000.000, "1.5m" = 1.500.000.</p>
     *
     * <p>Quy tắc (SPEC /pay v2):</p>
     * <ul>
     *   <li>K/k = 1.000, M/m = 1.000.000 - khong phan biet hoa/thuong.</li>
     *   <li>Cho phep so thap phân (dau phay Viet Nam hoac dau cham).</li>
     *   <li>Ket qua cuoi cung phai la so nguyen Point hop le - khong thi tu choi.</li>
     *   <li>Tu choi so âm, 0, NaN/Infinity, hậu tố sai, quá tràn (overflow).</li>
     * </ul>
     */
    public static BigDecimal parseFlexible(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        String normalized = raw.trim().replace(" ", "").replace("_", "").replace(',', '.');
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        // Tách hậu tố K/M (chỉ 1 ký tự cuối, không phân biệt hoa/thường)
        long multiplier = 1;
        String lower = normalized.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith("k")) {
            multiplier = 1_000L;
            normalized = normalized.substring(0, normalized.length() - 1);
        } else if (lower.endsWith("m")) {
            multiplier = 1_000_000L;
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty() || normalized.equals(".") || normalized.equals("-")) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        // Chỉ chấp nhận dạng số thập phân cơ bản (chặn NaN/Infinity/hex/ký tự lạ)
        if (!normalized.matches("\\d+(\\.\\d+)?")) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        BigDecimal scaled;
        try {
            scaled = value.multiply(BigDecimal.valueOf(multiplier));
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        // Phải là số nguyên Point (1.5m ok, 1.5555k không)
        BigDecimal integral = scaled.stripTrailingZeros();
        if (integral.scale() > 0) {
            throw new IllegalArgumentException("Số tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
        }
        // Chặn overflow: Point lưu tối đa 15 chữ số
        if (integral.precision() - integral.scale() > 15
                || integral.compareTo(BigDecimal.valueOf(999_999_999_999_999L)) > 0) {
            throw new IllegalArgumentException("Số tiền quá lớn.");
        }
        if (integral.signum() == 0) {
            throw new IllegalArgumentException("Số tiền phải lớn hơn 0.");
        }
        return integral.setScale(0);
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
