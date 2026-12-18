package com.rankquest.api.tax;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Danh muc thue. Cac loai co san dung hang so; module co the dang ky loai rieng
 * qua {@link #registerCustom(String)} (CUSTOM_TAX).
 */
public final class TaxCategory {

    public static final String SHOP_BUY = "shop_buy";
    public static final String SHOP_SELL = "shop_sell";
    public static final String PLAYER_TRADE = "player_trade";
    public static final String AUCTION = "auction";
    public static final String TRANSFER = "transfer";
    public static final String REWARD = "reward";
    public static final String NONE = "none";

    private static final Set<String> DEFAULTS = Set.of(
            SHOP_BUY, SHOP_SELL, PLAYER_TRADE, AUCTION, TRANSFER, REWARD, NONE);
    private static final Set<String> CUSTOM = ConcurrentHashMap.newKeySet();

    private TaxCategory() {
    }

    public static String normalize(String id) {
        return id == null ? NONE : id.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    public static boolean isKnown(String id) {
        String normalized = normalize(id);
        return DEFAULTS.contains(normalized) || CUSTOM.contains(normalized);
    }

    /** Dang ky loai thue moi; tra ve id chuan hoa. */
    public static String registerCustom(String id) {
        String normalized = normalize(id);
        if (normalized.isEmpty() || NONE.equals(normalized)) {
            throw new IllegalArgumentException("tax category khong hop le: " + id);
        }
        CUSTOM.add(normalized);
        return normalized;
    }

    public static Set<String> defaults() {
        return DEFAULTS;
    }

    public static Set<String> custom() {
        return Set.copyOf(CUSTOM);
    }

    public static boolean isCustom(String id) {
        return CUSTOM.contains(normalize(id));
    }
}
