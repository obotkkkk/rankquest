package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Thong ke thue cho `/tax info`.
 *
 * @param scope        "server" hoac ten nguoi choi
 * @param days         so ngay lay thong ke
 * @param entries      so lan thu thue
 * @param byCategory   tong thue thuc nop theo danh muc
 * @param originalTax  tong thue goc (truoc khi Pet giam)
 * @param reduction    tong thue duoc Pet/Modifier giam
 * @param finalTax     tong thue thuc nop
 * @param serverBank   tong chuyen vao quy server
 * @param burn         tong da burn
 */
public record TaxStats(String scope,
                       int days,
                       long entries,
                       Map<String, BigDecimal> byCategory,
                       BigDecimal originalTax,
                       BigDecimal reduction,
                       BigDecimal finalTax,
                       BigDecimal serverBank,
                       BigDecimal burn) {

    public static TaxStats empty(String scope, int days) {
        return new TaxStats(scope, days, 0L, Map.of(), BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public BigDecimal category(String category) {
        return byCategory.getOrDefault(TaxCategory.normalize(category), BigDecimal.ZERO);
    }
}
