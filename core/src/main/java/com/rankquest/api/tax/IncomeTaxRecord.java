package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.List;

/**
 * Mot lan thu thue thu nhap ca nhan dinh ky (moi 3 ngay) tren so du Point.
 *
 * <p>Dung cho GUI `/thue`: moi o la mot lan thu, lore hien ngay thu, so thue va so du
 * con lai sau khi thu.</p>
 *
 * @param collectionId   id ban ghi
 * @param playerName     nguoi bi thu
 * @param periodStart    bat dau ky tinh thue (epoch millis)
 * @param periodEnd      ket thuc ky tinh thue (epoch millis)
 * @param assessedAt     thoi diem thu thue thuc te (epoch millis)
 * @param baseBalance    so du dung de tinh thue
 * @param originalTax    thue goc theo bieu luy tien
 * @param reduction      thue duoc Pet giam
 * @param finalTax       thue thuc thu
 * @param balanceAfter   so du con lai sau khi thu
 * @param modifierSources cac modifier da giam thue
 * @param brackets       mo ta bieu thue da ap dung
 */
public record IncomeTaxRecord(String collectionId,
                              String playerName,
                              long periodStart,
                              long periodEnd,
                              long assessedAt,
                              BigDecimal baseBalance,
                              BigDecimal originalTax,
                              BigDecimal reduction,
                              BigDecimal finalTax,
                              BigDecimal balanceAfter,
                              List<String> modifierSources,
                              String brackets) {

    public IncomeTaxRecord {
        originalTax = originalTax == null ? BigDecimal.ZERO : originalTax;
        reduction = reduction == null ? BigDecimal.ZERO : reduction;
        finalTax = finalTax == null ? BigDecimal.ZERO : finalTax;
        baseBalance = baseBalance == null ? BigDecimal.ZERO : baseBalance;
        balanceAfter = balanceAfter == null ? BigDecimal.ZERO : balanceAfter;
        modifierSources = modifierSources == null ? List.of() : List.copyOf(modifierSources);
        brackets = brackets == null ? "" : brackets;
    }
}
