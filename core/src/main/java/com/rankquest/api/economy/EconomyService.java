package com.rankquest.api.economy;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;

/**
 * API kinh te tap trung cua Core. Cac module chi nen dung interface nay
 * (hoac EconomyManager cu da duoc bao toan).
 */
public interface EconomyService {

    BigDecimal getBalance(AccountRef account);

    void getBalanceAsync(AccountRef account, Consumer<BigDecimal> callback);

    /** Nap tien vao tai khoan (he thong in tien). */
    TransactionResult deposit(AccountRef account, BigDecimal amount, String reason, String idempotencyKey,
                              String actor);

    /** Rut tien khoi tai khoan (he thong huy tien). */
    TransactionResult withdraw(AccountRef account, BigDecimal amount, String reason, String idempotencyKey,
                               String actor);

    /** Chuyen tien giua 2 tai khoan, co the kem thue TRANSFER_TAX. */
    TransactionResult transfer(AccountRef from, AccountRef to, BigDecimal amount, String reason,
                               String idempotencyKey, String actor);

    /** Chay giao dich tong quat qua TransactionService. */
    TransactionResult executeTransaction(TransactionRequest request);

    TransactionService transactionService();

    com.rankquest.api.tax.TaxService taxService();

    /** Tien te dang dung (id, ten hien thi, so thap phan). */
    Currency currency();

    /** Doc thong tin tien te tap trung, module khong tu hard-code ky hieu. */
    record Currency(String id, String displayName, int decimals) {
        public Currency {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("currency id khong duoc rong");
            }
            if (displayName == null || displayName.isBlank()) {
                displayName = id;
            }
            if (decimals < 0) {
                decimals = 0;
            }
        }
    }

    /** Lich su gan day cua tai khoan. */
    List<TransactionService.TransactionRecord> history(AccountRef account, int limit);
}
