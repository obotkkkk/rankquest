package com.rankquest.api.economy;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loai giao dich kinh te. Module co the dang ky loai rieng qua {@link #register(String)}
 * (khong can sua Core).
 */
public final class TransactionType {

    public static final String SHOP_BUY = "shop_buy";
    public static final String SHOP_SELL = "shop_sell";
    public static final String SHOP_REFUND = "shop_refund";
    public static final String PLAYER_TRADE = "player_trade";
    public static final String AUCTION = "auction";
    public static final String TRANSFER = "transfer";
    public static final String REWARD = "reward";
    public static final String ADMIN = "admin";
    public static final String DEPOSIT = "deposit";
    public static final String WITHDRAW = "withdraw";
    public static final String PET = "pet";
    /** Thu thue (vd TNCN dinh ky tren so du). */
    public static final String TAX_INCOME = "tax_income";
    /** Thu thue giao dich (mua/ban/chuyen). */
    public static final String TAX_TRANSACTION = "tax_transaction";
    /** Phat / phi dich vu (khong phai thue). */
    public static final String FEE = "fee";
    public static final String CUSTOM = "custom";

    private static final Set<String> EXTRA = ConcurrentHashMap.newKeySet();

    private TransactionType() {
    }

    /** Dang ky mot loai giao dich moi; tra ve id da chuan hoa. */
    public static String register(String id) {
        String normalized = normalize(id);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("transaction type khong duoc rong");
        }
        EXTRA.add(normalized);
        return normalized;
    }

    public static String normalize(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    public static boolean isKnown(String id) {
        String normalized = normalize(id);
        return switch (normalized) {
            case SHOP_BUY, SHOP_SELL, SHOP_REFUND, PLAYER_TRADE, AUCTION, TRANSFER, REWARD, ADMIN,
                 DEPOSIT, WITHDRAW, PET, CUSTOM -> true;
            default -> EXTRA.contains(normalized);
        };
    }

    public static Set<String> registered() {
        return Set.copyOf(EXTRA);
    }
}
