package com.rankquest.api.tax;

import java.math.BigDecimal;

/**
 * Chinh sach phan bo thue thuc thu (sau khi Pet giam) vao quy server va burn.
 *
 * <p>Mac dinh 70% vao quy server, 30% burn. Tong hai ty le phai bang 1.</p>
 */
public interface RoutingPolicy {

    /** Ty le vao quy server (0..1). */
    BigDecimal serverBankShare();

    /** Ty le burn (0..1). */
    BigDecimal burnShare();

    void setShares(BigDecimal serverBankShare, BigDecimal burnShare, String actor);

    /** Phan bo so thue thuc thu; tong hai phan luon bang {@code finalTax}. */
    TaxRouting route(String category, BigDecimal finalTax);
}
