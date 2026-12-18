package com.rankquest.gachapet;

/**
 * Schema cho các thuộc tính (attribute key → type) của Pet trong gachapet.
 * Các key này được ghi vào Pet.attributes của Core và được đọc bởi
 * GpTaxModifierProvider / GpPetEffect để áp dụng buff và giảm thuế.
 *
 * <p>Kiểu dữ liệu:
 * - {@code _percent} → decimal (0..1), ví dụ 0.05 = 5%
 * - {@code _flat}    → int
 * - {@code _string}  → text tự do</p>
 */
public final class GpPetStatSchema {

    private GpPetStatSchema() {}

    // ===== Thuộc tính hiệu ứng buff =====

    /** Giảm % thuế TNCN (income-tax). Ví dụ "0.10" = giảm 10% thuế phải nộp. */
    public static final String ATTR_TAX_INCOME_REDUCE = "tax_income_reduce_percent";

    /** Giảm % thuế shop buy. Ví dụ "0.05" = giảm 5% thuế mua hàng. */
    public static final String ATTR_TAX_SHOP_BUY_REDUCE = "tax_shop_buy_reduce_percent";

    /** Giảm % thuế shop sell. Ví dụ "0.15" = giảm 15% thuế khi bán đồ. */
    public static final String ATTR_TAX_SHOP_SELL_REDUCE = "tax_shop_sell_reduce_percent";

    /** Giảm % thuế tất cả giao dịch chung (fallback nếu không có loại trên). */
    public static final String ATTR_TAX_GENERAL_REDUCE = "tax_general_reduce_percent";

    // ===== Các stat buff khác =====

    /** Tăng % sức tấn công (combat). */
    public static final String ATTR_ATTACK_POWER = "attack_power_percent";

    /** Tăng % tốc độ di chuyển. */
    public static final String ATTR_MOVEMENT_SPEED = "movement_speed_percent";

    /** Tăng % hiệu quả đào block. */
    public static final String ATTR_MINING_EFFICIENCY = "mining_efficiency_percent";

    /** Tăng % hồi máu mỗi giây. */
    public static final String ATTR_HEALTH_REGEN = "health_regen_per_sec";

    /** Tăng % may mắn đánh cá. */
    public static final String ATTR_FISHING_LUCK = "fishing_luck_percent";

    /** Tăng % kinh nghiệm nhận được. */
    public static final String ATTR_XP_GAIN = "xp_gain_percent";

    /** Giảm % sát thương nhận vào. */
    public static final String ATTR_DAMAGE_REDUCTION = "damage_reduction_percent";

    /** Tăng số lượng quặng bỏ ra khi đào. */
    public static final String ATTR_FORTUNE_LEVEL = "fortune_level";

    // ===== Utility =====

    /** Parse giá trị từ string thành BigDecimal (dùng cho các _percent attributes). */
    public static java.math.BigDecimal parsePercent(String raw) {
        if (raw == null || raw.isBlank()) return java.math.BigDecimal.ZERO;
        try {
            return new java.math.BigDecimal(raw.trim()).max(java.math.BigDecimal.ZERO)
                    .min(java.math.BigDecimal.ONE);
        } catch (Exception e) {
            return java.math.BigDecimal.ZERO;
        }
    }

    /** Parse giá trị flat từ string thành int. */
    public static int parseInt(String raw) {
        if (raw == null || raw.isBlank()) return 0;
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (Exception e) {
            return 0;
        }
    }

    /** Kiểm tra xem key có phải thuộc tính giảm thuế hay không. */
    public static boolean isTaxAttr(String key) {
        return key != null && (key.endsWith("_reduce_percent") || key.equals(ATTR_TAX_GENERAL_REDUCE));
    }

    /** Lấy danh sách tất cả tax attributes để validate trong PetConfig. */
    public static java.util.List<String> allTaxAttributes() {
        return java.util.List.of(
                ATTR_TAX_INCOME_REDUCE,
                ATTR_TAX_SHOP_BUY_REDUCE,
                ATTR_TAX_SHOP_SELL_REDUCE,
                ATTR_TAX_GENERAL_REDUCE
        );
    }
}
