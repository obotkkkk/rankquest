package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.List;

/**
 * Mot dong lich su thu thue (dung cho `/tax lichsu` va giao dien quan tri).
 *
 * @param id              id ban ghi
 * @param transactionId   giao dich lien quan (co the null voi thue dinh ky)
 * @param category        danh muc thue
 * @param incomeSource    nguon thu nhap
 * @param baseAmount      so tien goc
 * @param originalTax     thue goc
 * @param reduction       thue duoc giam
 * @param finalTax        thue thuc thu
 * @param serverBank      phan vao quy server
 * @param burn            phan burn
 * @param modifierSources modifier da dung
 * @param createdAt       thoi diem (epoch millis)
 */
public record TaxHistoryRow(String id,
                            String transactionId,
                            String category,
                            String incomeSource,
                            BigDecimal baseAmount,
                            BigDecimal originalTax,
                            BigDecimal reduction,
                            BigDecimal finalTax,
                            BigDecimal serverBank,
                            BigDecimal burn,
                            List<String> modifierSources,
                            long createdAt) {

    public TaxHistoryRow {
        category = TaxCategory.normalize(category);
        originalTax = originalTax == null ? BigDecimal.ZERO : originalTax;
        reduction = reduction == null ? BigDecimal.ZERO : reduction;
        finalTax = finalTax == null ? BigDecimal.ZERO : finalTax;
        serverBank = serverBank == null ? BigDecimal.ZERO : serverBank;
        burn = burn == null ? BigDecimal.ZERO : burn;
        baseAmount = baseAmount == null ? BigDecimal.ZERO : baseAmount;
        modifierSources = modifierSources == null ? List.of() : List.copyOf(modifierSources);
        incomeSource = incomeSource == null ? IncomeSource.NONE : incomeSource;
    }
}
