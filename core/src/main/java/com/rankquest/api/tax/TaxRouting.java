package com.rankquest.api.tax;

import java.math.BigDecimal;

/**
 * Ket qua phan bo so thue THUC THU vao quy server va phan huy (burn).
 *
 * <p>Luon dung tren so thue sau khi Pet giam: khong bao gio phan bo tren so thue goc.</p>
 *
 * @param finalTax   tong thue thuc thu
 * @param serverBank phan chuyen vao quy server
 * @param burn       phan huy khoi nen kinh te
 */
public record TaxRouting(BigDecimal finalTax, BigDecimal serverBank, BigDecimal burn) {

    public TaxRouting {
        finalTax = finalTax == null ? BigDecimal.ZERO : finalTax;
        serverBank = serverBank == null ? BigDecimal.ZERO : serverBank;
        burn = burn == null ? BigDecimal.ZERO : burn;
    }

    public static TaxRouting allToBank(BigDecimal tax) {
        BigDecimal value = tax == null ? BigDecimal.ZERO : tax;
        return new TaxRouting(value, value, BigDecimal.ZERO);
    }

    /** Tong phan bo phai bang dung so thue thuc thu. */
    public boolean balanced() {
        return serverBank.add(burn).compareTo(finalTax) == 0;
    }
}
