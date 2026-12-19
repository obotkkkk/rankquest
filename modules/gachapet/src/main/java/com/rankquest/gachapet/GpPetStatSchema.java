package com.rankquest.gachapet;

import java.math.BigDecimal;
import java.util.List;

/**
 * Schema các thuộc tính (attribute) của pet, lưu trong {@code Pet.attributes} của Core.
 * <p>Giá trị dạng string: {@code _percent} là số thực 0..1 (0.05 = 5%), các stat khác là số.</p>
 */
public final class GpPetStatSchema {

    private GpPetStatSchema() {
    }

    // ===== Giảm thuế (đọc bởi GpTaxModifierProvider) =====

    /** Giảm % thuế TNCN định kỳ. */
    public static final String ATTR_TAX_INCOME_REDUCE = "tax_income_reduce_percent";
    /** Giảm % thuế mua hàng shop. */
    public static final String ATTR_TAX_SHOP_BUY_REDUCE = "tax_shop_buy_reduce_percent";
    /** Giảm % thuế bán đồ cho shop. */
    public static final String ATTR_TAX_SHOP_SELL_REDUCE = "tax_shop_sell_reduce_percent";
    /** Giảm % chung (fallback cho shop mua + bán). */
    public static final String ATTR_TAX_GENERAL_REDUCE = "tax_general_reduce_percent";

    // ===== Buff khác =====

    public static final String ATTR_MOVEMENT_SPEED = "movement_speed_percent";
    public static final String ATTR_ATTACK_POWER = "attack_power_percent";
    public static final String ATTR_HEALTH_REGEN = "health_regen_per_sec";
    public static final String ATTR_MINING_EFFICIENCY = "mining_efficiency_percent";
    public static final String ATTR_DAMAGE_REDUCTION = "damage_reduction_percent";
    public static final String ATTR_FISHING_LUCK = "fishing_luck_percent";
    public static final String ATTR_XP_GAIN = "xp_gain_percent";

    /** Tất cả các key giảm thuế. */
    public static List<String> taxAttributes() {
        return List.of(ATTR_TAX_INCOME_REDUCE, ATTR_TAX_SHOP_BUY_REDUCE,
                ATTR_TAX_SHOP_SELL_REDUCE, ATTR_TAX_GENERAL_REDUCE);
    }

    /** Parse 0..1, sai format hoặc ngoài khoảng -> 0. */
    public static BigDecimal parsePercent(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(raw.trim());
            if (value.signum() < 0) {
                return BigDecimal.ZERO;
            }
            // Chấp nhận cả dạng phần trăm 5 (=5%) lẫn 0.05 (=5%) - normalize scale 4
            if (value.compareTo(BigDecimal.ONE) > 0) {
                if (value.compareTo(BigDecimal.valueOf(100)) <= 0) {
                    return value.divide(BigDecimal.valueOf(100), 4, java.math.RoundingMode.HALF_UP);
                }
                return BigDecimal.ONE;
            }
            return value.setScale(4, java.math.RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    /** Parse số nguyên >= 0. */
    public static int parseInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
