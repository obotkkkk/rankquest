package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.List;

/**
 * Ket qua tinh thue.
 *
 * @param category          danh muc thue
 * @param baseAmount        so tien goc (voi TNCN: so du / thu nhap tinh thue)
 * @param rate              ty le % da ap dung (0 neu khong ap dung)
 * @param mode              cach tinh
 * @param side              ben chiu thue
 * @param taxAmount         so thue THUC NOP (sau khi Pet giam)
 * @param finalAmount       so tien cuoi cung theo huong giao dich
 *                          (PAYER: base + tax, RECEIVER: base - tax, NONE: base)
 * @param applied           co thu thue hay khong
 * @param exempt            duoc mien thue
 * @param exemptionReason   ly do mien thue (null neu khong mien)
 * @param originalTaxAmount so thue truoc khi Pet/Modifier giam
 * @param reductionAmount   so thue duoc giam
 * @param modifierSources   id cac modifier da dung (vd {@code pet:wolf:bite})
 * @param incomeSource      nguon thu nhap (IncomeSource), co the null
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
                        String exemptionReason,
                        BigDecimal originalTaxAmount,
                        BigDecimal reductionAmount,
                        List<String> modifierSources,
                        String incomeSource) {

    public TaxResult {
        category = TaxCategory.normalize(category);
        baseAmount = baseAmount == null ? BigDecimal.ZERO : baseAmount;
        rate = rate == null ? BigDecimal.ZERO : rate;
        mode = mode == null ? TaxMode.PERCENTAGE : mode;
        side = side == null ? TaxSide.NONE : side;
        taxAmount = taxAmount == null ? BigDecimal.ZERO : taxAmount;
        finalAmount = finalAmount == null ? baseAmount : finalAmount;
        originalTaxAmount = originalTaxAmount == null ? taxAmount : originalTaxAmount;
        reductionAmount = reductionAmount == null ? BigDecimal.ZERO : reductionAmount;
        modifierSources = modifierSources == null ? List.of() : List.copyOf(modifierSources);
        incomeSource = incomeSource == null || incomeSource.isBlank()
                ? IncomeSource.NONE : IncomeSource.normalize(incomeSource);
    }

    /** Tuong thich nguoc: ket qua khong co modifier. */
    public TaxResult(String category, BigDecimal baseAmount, BigDecimal rate, TaxMode mode,
                     TaxSide side, BigDecimal taxAmount, BigDecimal finalAmount, boolean applied,
                     boolean exempt, String exemptionReason) {
        this(category, baseAmount, rate, mode, side, taxAmount, finalAmount, applied, exempt,
                exemptionReason, taxAmount, BigDecimal.ZERO, List.of(), IncomeSource.NONE);
    }

    public static TaxResult none(String category, BigDecimal baseAmount) {
        BigDecimal base = baseAmount == null ? BigDecimal.ZERO : baseAmount;
        return new TaxResult(category, base, BigDecimal.ZERO, TaxMode.PERCENTAGE, TaxSide.NONE,
                BigDecimal.ZERO, base, false, false, null, BigDecimal.ZERO, BigDecimal.ZERO,
                List.of(), IncomeSource.NONE);
    }

    /** Co Pet/Modifier giam thue hay khong. */
    public boolean reduced() {
        return reductionAmount.signum() > 0;
    }

    public TaxResult withIncomeSource(String source) {
        return new TaxResult(category, baseAmount, rate, mode, side, taxAmount, finalAmount, applied,
                exempt, exemptionReason, originalTaxAmount, reductionAmount, modifierSources, source);
    }
}
