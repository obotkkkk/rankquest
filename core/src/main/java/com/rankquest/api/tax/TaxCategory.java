package com.rankquest.api.tax;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Danh muc thue dung chung cho toan bo RankQuest.
 *
 * <p>Moi danh muc co mot id chuan (canonical). Cac ten cu van duoc chap nhan lam
 * <b>alias</b> (vd {@code shop_buy} -&gt; {@code shop_buy_tax}) nen config cu, cac
 * lệnh admin cu va cac module chua nang cap van chay dung.</p>
 *
 * <p>Phan loai ro rang:</p>
 * <ul>
 *   <li><b>Thue</b> (TaxService thu va RoutingPolicy phan bo): income, shop_buy, shop_sell,
 *       tx, lottery, transfer, bank_transfer, wealth, reward, custom.</li>
 *   <li><b>Phi dich vu</b> (khong phai thue, khong duoc Pet giam): {@code auction_fee}.
 *       Phi nay do module shop tu thu va ghi so cai rieng.</li>
 * </ul>
 */
public final class TaxCategory {

    // ---------------- thue ----------------

    /** Thue thu nhap ca nhan (bieu thue luy tien, TaxMode.PROGRESSIVE). */
    public static final String INCOME_TAX = "income_tax";
    /** Thue nguoi mua tra khi mua hang trong shop. */
    public static final String SHOP_BUY_TAX = "shop_buy_tax";
    /** Thue nguoi ban chiu khi ban hang cho shop. */
    public static final String SHOP_SELL_TAX = "shop_sell_tax";
    /** Thue giao dich Tai Xiu (chi tren loi nhuan rong). */
    public static final String TX_TAX = "tx_tax";
    /** Thue ve so / trung thuong. */
    public static final String LOTTERY_TAX = "lottery_tax";
    /** Thue chuyen Point giua nguoi choi (/pay). */
    public static final String TRANSFER_TAX = "transfer_tax";
    /** Thue khi chuyen tien vao/ra tai khoan ngan hang (module banking). */
    public static final String BANK_TRANSFER_TAX = "bank_transfer_tax";
    /** Thue tai san (danh theo so du, module danh thu dinh ky). */
    public static final String WEALTH_TAX = "wealth_tax";
    /** Thue giao dich nguoi-nguoi tong quat (trade GUI...). */
    public static final String PLAYER_TRADE_TAX = "player_trade_tax";
    /** Thue thuong (neu server muon danh thue len phan thuong). */
    public static final String REWARD_TAX = "reward_tax";
    /** Danh muc tu dang ky cho module tuong lai. */
    public static final String CUSTOM_TAX = "custom_tax";

    // ---------------- phi dich vu (khong phai thue) ----------------

    /** Phi dau gia cua module shop (5%) - phi dich vu, khong phai thue. */
    public static final String AUCTION_FEE = "auction_fee";

    /** Khong danh thue. */
    public static final String NONE = "none";

    // ---------------- alias tuong thich nguoc ----------------

    /** @deprecated dung {@link #SHOP_BUY_TAX}. */
    @Deprecated
    public static final String SHOP_BUY = SHOP_BUY_TAX;
    /** @deprecated dung {@link #SHOP_SELL_TAX}. */
    @Deprecated
    public static final String SHOP_SELL = SHOP_SELL_TAX;
    /** @deprecated dung {@link #PLAYER_TRADE_TAX}. */
    @Deprecated
    public static final String PLAYER_TRADE = PLAYER_TRADE_TAX;
    /** @deprecated dung {@link #AUCTION_FEE}. */
    @Deprecated
    public static final String AUCTION = AUCTION_FEE;
    /** @deprecated dung {@link #TRANSFER_TAX}. */
    @Deprecated
    public static final String TRANSFER = TRANSFER_TAX;
    /** @deprecated dung {@link #REWARD_TAX}. */
    @Deprecated
    public static final String REWARD = REWARD_TAX;

    private static final Map<String, String> ALIASES = new LinkedHashMap<>();
    private static final Set<String> DEFAULTS;
    private static final Set<String> FEES = Set.of(AUCTION_FEE);
    private static final Set<String> CUSTOM = ConcurrentHashMap.newKeySet();

    static {
        // thue
        ALIASES.put("shop_buy", SHOP_BUY_TAX);
        ALIASES.put("buy", SHOP_BUY_TAX);
        ALIASES.put("shop_sell", SHOP_SELL_TAX);
        ALIASES.put("sell", SHOP_SELL_TAX);
        ALIASES.put("taixiu", TX_TAX);
        ALIASES.put("tx", TX_TAX);
        ALIASES.put("lottery", LOTTERY_TAX);
        ALIASES.put("veso", LOTTERY_TAX);
        ALIASES.put("transfer", TRANSFER_TAX);
        ALIASES.put("pay", TRANSFER_TAX);
        ALIASES.put("bank", BANK_TRANSFER_TAX);
        ALIASES.put("banking", BANK_TRANSFER_TAX);
        ALIASES.put("wealth", WEALTH_TAX);
        ALIASES.put("player_trade", PLAYER_TRADE_TAX);
        ALIASES.put("trade", PLAYER_TRADE_TAX);
        ALIASES.put("reward", REWARD_TAX);
        ALIASES.put("income", INCOME_TAX);
        ALIASES.put("tncn", INCOME_TAX);
        ALIASES.put("auction", AUCTION_FEE);
        ALIASES.put("custom", CUSTOM_TAX);

        Set<String> all = new java.util.LinkedHashSet<>(ALIASES.values());
        all.add(INCOME_TAX);
        all.add(CUSTOM_TAX);
        all.add(AUCTION_FEE);
        all.add(NONE);
        DEFAULTS = Set.copyOf(all);
    }

    private TaxCategory() {
    }

    /** Chuan hoa id ve dang canonical (alias -&gt; id chuan). */
    public static String normalize(String id) {
        if (id == null) {
            return NONE;
        }
        String value = id.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (value.isEmpty()) {
            return NONE;
        }
        if (DEFAULTS.contains(value)) {
            return value;
        }
        String alias = ALIASES.get(value);
        return alias == null ? value : alias;
    }

    public static boolean isKnown(String id) {
        String normalized = normalize(id);
        return DEFAULTS.contains(normalized) || CUSTOM.contains(normalized);
    }

    /** Phi dich vu (khong phai thue) - Pet khong duoc giam. */
    public static boolean isFee(String id) {
        return FEES.contains(normalize(id));
    }

    /** Dang ky danh muc thue moi; tra ve id chuan hoa. */
    public static String registerCustom(String id) {
        String normalized = normalize(id);
        if (normalized.isEmpty() || NONE.equals(normalized) || DEFAULTS.contains(normalized)) {
            if (CUSTOM.contains(normalized)) {
                return normalized;
            }
            throw new IllegalArgumentException("tax category khong hop le: " + id);
        }
        CUSTOM.add(normalized);
        return normalized;
    }

    /** Danh muc co san (chua gom danh muc tu dang ky). */
    public static Set<String> defaults() {
        return DEFAULTS;
    }

    /** Danh muc thue (khong gom phi va none) - dung cho /core tax info va tab-complete. */
    public static Set<String> taxCategories() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>(DEFAULTS);
        out.remove(AUCTION_FEE);
        out.remove(NONE);
        return Set.copyOf(out);
    }

    public static Set<String> custom() {
        return Set.copyOf(CUSTOM);
    }

    public static boolean isCustom(String id) {
        return CUSTOM.contains(normalize(id));
    }

    /** Xoa danh muc tu dang ky (dung trong test). */
    public static void unregisterCustom(String id) {
        CUSTOM.remove(normalize(id));
    }
}
