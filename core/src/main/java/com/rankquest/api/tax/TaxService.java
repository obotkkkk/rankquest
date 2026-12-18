package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;

/**
 * API thue tap trung cua Core. Moi module phai hoi TaxService thay vi tu tinh thue.
 *
 * <p>Thay doi cau hinh thue (rate/fixed/min/max/enabled/side...) duoc phep luc chay,
 * luu vao DB de khong mat khi restart, va co the reset ve mac dinh trong file JSON.</p>
 *
 * <p>Thu tu xu ly mot lan thu thue:</p>
 * <ol>
 *   <li>tinh thue goc theo {@link TaxPolicy}</li>
 *   <li>ap dung modifier (Pet...) -&gt; thue thuc nop</li>
 *   <li>{@link RoutingPolicy} phan bo thue thuc nop vao quy server / burn</li>
 *   <li>ledger ghi originalTax, reduction, finalTax, serverBank, burn, modifierSources</li>
 * </ol>
 */
public interface TaxService {

    /** Tinh thue cho mot ngu canh (co ap dung Pet modifier neu co player). */
    TaxResult calculate(TaxContext context);

    /** Tinh thue co modifier cho mot nguoi choi cu the (server-authoritative). */
    TaxResult calculateWithModifiers(UUID playerId, BigDecimal amount, String category,
                                     IncomeSource source);

    /** Tinh thue goc, KHONG ap dung modifier (dung cho thong ke/kiem tra). */
    TaxResult calculateBase(TaxContext context);

    /** Lay chinh sach hien tai (da merge file config + thay doi luc chay). */
    TaxPolicy policy(String category);

    Map<String, TaxPolicy> policies();

    /** Snapshot toan bo cau hinh thue de xem/log. */
    Map<String, Object> snapshot();

    boolean globallyEnabled();

    void setGloballyEnabled(boolean enabled, String actor);

    void setEnabled(String category, boolean enabled, String actor);

    void setMode(String category, TaxMode mode, String actor);

    void setRate(String category, BigDecimal rate, String actor);

    void setFixed(String category, BigDecimal fixed, String actor);

    void increase(String category, BigDecimal delta, String actor);

    void decrease(String category, BigDecimal delta, String actor);

    void setLimits(String category, BigDecimal min, BigDecimal max, String actor);

    void setPerItem(String category, boolean perItem, String actor);

    void setSide(String category, TaxSide side, String actor);

    /** Nguong toi thieu: duoi muc nay khong thu thue (vd /pay duoi 500.000). */
    void setMinimumAmount(String category, BigDecimal minimum, String actor);

    /** Xoa thay doi luc chay cua danh muc, quay ve mac dinh trong file. */
    void reset(String category, String actor);

    /** Dang ky danh muc thue moi (CUSTOM_TAX) va tra ve id chuan hoa. */
    String registerCategory(String category, String actor);

    Set<String> categories();

    void addExemption(String playerName, String actor);

    void removeExemption(String playerName, String actor);

    void addPermissionExemption(String permission, String actor);

    void removePermissionExemption(String permission, String actor);

    Set<String> exemptPlayers();

    Set<String> exemptPermissions();

    /**
     * Cai dat bo kiem tra quyen cho node mien thue (module rank co the dang ky).
     * Mac dinh: khong ai co node (chi danh sach players trong config/DB co tac dung).
     */
    void setPermissionResolver(BiPredicate<String, String> resolver);

    /** Nap lai file cau hinh (admin reload). */
    void reload();

    /** Tien te cau hinh cho thue. */
    com.rankquest.api.economy.EconomyService.Currency currency();

    // ---------------- Pet modifier / routing / TNCN ----------------

    /** He thong modifier (Pet) - khong co provider thi khong giam thue. */
    TaxModifierService modifiers();

    /** Dang ky provider giam thue (Pet Module goi ham nay, khong phai sua Core). */
    void registerModifierProvider(String providerId, TaxModifierProvider provider);

    void unregisterModifierProvider(String providerId);

    /** Chinh sach phan bo thue thuc thu vao quy server / burn. */
    RoutingPolicy routing();

    /** Bieu thue luy tien cua TNCN. */
    List<TaxBracket> incomeBrackets();

    void setIncomeBrackets(List<TaxBracket> brackets, String actor);

    /** Nguon thu nhap chiu TNCN (rong = khong danh TNCN tu dong). */
    Set<String> taxableIncomeSources();

    /** Nguon thu nhap nay co bi danh TNCN hay khong (theo cau hinh). */
    boolean incomeTaxAppliesToSource(String incomeSource);

    void setTaxableIncomeSources(List<String> sources, String actor);

    /** Chu ky thu TNCN tren so du (ngay). Mac dinh 3. */
    int incomeTaxIntervalDays();

    void setIncomeTaxIntervalDays(int days, String actor);

    // ---------------- thong ke ----------------

    /**
     * Thong ke thue trong {@code days} ngay.
     *
     * @param playerName null = toan server
     */
    TaxStats stats(String playerName, int days);

    /** Danh sach lan thu thue gan day (cua mot nguoi choi, hoac toan server neu null). */
    List<TaxHistoryRow> recentTaxes(String playerName, int limit);
}
