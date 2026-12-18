package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * API thue tap trung cua Core. Moi module phai hoi TaxService thay vi tu tinh thue.
 *
 * <p>Thay doi cau hinh thue (rate/fixed/min/max/enabled/side...) duoc phep luc chay,
 * luu vao DB de khong mat khi restart, va co the reset ve mac dinh trong file JSON.</p>
 */
public interface TaxService {

    /** Tinh thue cho mot ngu canh (server-authoritative). */
    TaxResult calculate(TaxContext context);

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
}
