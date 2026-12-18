package com.rankquest.api.tax;

import java.math.BigDecimal;

/**
 * Ket qua tinh thue.
 *
 * @param category        danh muc thue
 * @param baseAmount      so tien goc
 * @param rate            ty le % da ap dung (0 neu khong ap dung)
 * @param mode            cach tinh
 * @param side            ben chiu thue
 * @param taxAmount       so thue
 * @param finalAmount     so tien cuoi cung theo huong giao dich
 *                        (PAYER: base + tax, RECEIVER: base - tax, NONE: base)
 * @param applied         co thu thue hay khong
 * @param exempt          duoc mien thue
 * @param exemptionReason ly do mien thue (null neu khong mien)
 */
public record TaxResult(String category,
                        BigDecimal baseAmount,
                        BigDecimal rate,
                        TaxMode mode,
                        TaxSide side,
                        BigDecimal taxAmount,
                        BigDecimal finalAmount,
                        boolean applied,
                        boolean exempt,
                        String exemptionReason) {

    public static TaxResult none(String category, BigDecimal baseAmount) {
        BigDecimal base = baseAmount == null ? BigDecimal.ZERO : baseAmount;
        return new TaxResult(category, base, BigDecimal.ZERO, TaxMode.PERCENTAGE, TaxSide.NONE,
                BigDecimal.ZERO, base, false, false, null);
    }
}
