package com.rankquest.api.tax;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nguon thu nhap - dung de phan biet cung mot danh muc thue nhung nguon khac nhau
 * (vd TNCN danh tren thuong Tai Xiu, thuong nhiem vu, lai ngan hang...).
 *
 * <p>Module co the dang ky nguon rieng bang {@link #register(String)}.</p>
 */
public final class IncomeSource {

    public static final String NONE = "none";
    public static final String SHOP_BUY = "shop_buy";
    public static final String SHOP_SELL = "shop_sell";
    public static final String TX_WIN = "tx_win";
    public static final String TX_BET = "tx_bet";
    public static final String LOTTERY_WIN = "lottery_win";
    public static final String LOTTERY_TICKET = "lottery_ticket";
    public static final String PLAYER_PAY = "player_pay";
    public static final String BANK_TRANSFER = "bank_transfer";
    public static final String QUEST_REWARD = "quest_reward";
    public static final String TOP_REWARD = "top_reward";
    public static final String AUCTION = "auction";
    public static final String DUEL_WIN = "duel_win";
    public static final String PERIODIC_INCOME_TAX = "periodic_income_tax";
    public static final String ADMIN = "admin";
    public static final String CUSTOM_SOURCE = "custom";

    private static final Set<String> CUSTOM_REGISTERED = ConcurrentHashMap.newKeySet();

    private IncomeSource() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return NONE;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        return value.isEmpty() ? NONE : value;
    }

    public static boolean isKnown(String raw) {
        return !NONE.equals(normalize(raw)) || NONE.equals(raw == null ? null : raw.trim());
    }

    /** Dang ky nguon thu nhap moi (module tuong lai). */
    public static String register(String raw) {
        String id = normalize(raw);
        if (id.isEmpty() || NONE.equals(id)) {
            throw new IllegalArgumentException("income source khong hop le: " + raw);
        }
        CUSTOM_REGISTERED.add(id);
        return id;
    }

    public static Set<String> custom() {
        return Set.copyOf(CUSTOM_REGISTERED);
    }
}
