package com.rankquest.api.tax;

import com.rankquest.api.economy.AccountRef;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Ngu canh tinh thue: dung mot cho cho ca giao dich, shop, auction, trade...
 *
 * @param category      danh muc thue (TaxCategory)
 * @param baseAmount    so tien goc (chua thue)
 * @param quantity      so luong vat pham (cho per-item tax)
 * @param payer         tai khoan tra tien
 * @param receiver      tai khoan nhan tien
 * @param transactionType loai giao dich (TransactionType), co the null
 * @param playerName    nguoi choi lien quan (de kiem tra mien thue), co the null
 * @param metadata      du lieu them cho module (khong bat buoc)
 */
public record TaxContext(String category,
                         BigDecimal baseAmount,
                         int quantity,
                         AccountRef payer,
                         AccountRef receiver,
                         String transactionType,
                         String playerName,
                         Map<String, String> metadata) {

    public TaxContext {
        category = TaxCategory.normalize(category);
        baseAmount = baseAmount == null ? BigDecimal.ZERO : baseAmount;
        quantity = Math.max(1, quantity);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public static TaxContext of(String category, BigDecimal baseAmount) {
        return new TaxContext(category, baseAmount, 1, null, null, null, null, Map.of());
    }
}
