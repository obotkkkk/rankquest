package com.rankquest.economyshop;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Một vật phẩm trong cấu hình shop (item + component + giá mua/bán).
 *
 * <p>Khóa duy nhất của vật phẩm là {@code item} cộng với component
 * (phù phép, thuốc) nên cùng một item có thể xuất hiện nhiều lần với dữ liệu
 * component khác nhau (ví dụ sách phù phép khác cấp).</p>
 */
public record ShopItemDef(
        String categoryId,
        String itemId,
        Map<String, Integer> enchantments,
        String potionId,
        BigDecimal buyPrice,
        BigDecimal sellPrice) {

    public ShopItemDef {
        Objects.requireNonNull(categoryId, "categoryId");
        Objects.requireNonNull(itemId, "itemId");
        enchantments = enchantments == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(enchantments));
        Objects.requireNonNull(buyPrice, "buyPrice");
        Objects.requireNonNull(sellPrice, "sellPrice");
    }

    public boolean buyEnabled() {
        return buyPrice.signum() > 0;
    }

    public boolean sellEnabled() {
        return sellPrice.signum() > 0;
    }

    /** Khóa ổn định của item + component, dùng để phát hiện trùng trong file cấu hình. */
    public String key() {
        StringBuilder sb = new StringBuilder(itemId);
        if (!enchantments.isEmpty()) {
            sb.append("|ench=");
            enchantments.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByKey())
                    .forEach(e -> sb.append(e.getKey()).append(':').append(e.getValue()).append(','));
        }
        if (potionId != null) {
            sb.append("|potion=").append(potionId);
        }
        return sb.toString();
    }

    public boolean hasComponents() {
        return !enchantments.isEmpty() || potionId != null;
    }
}
