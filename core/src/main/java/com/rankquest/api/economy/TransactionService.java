package com.rankquest.api.economy;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Lich su giao dich tap trung (bang core_transactions). */
public interface TransactionService {

    /** Chay dong bo (tu thread DB hoac tu test). Tren server thread nen dung {@link #executeAsync}. */
    TransactionResult execute(TransactionRequest request);

    /** Chay tren thread DB roi goi callback tren server thread. */
    void executeAsync(TransactionRequest request, java.util.function.Consumer<TransactionResult> callback);

    Optional<TransactionRecord> getTransaction(String transactionId);

    /** Giao dich lien quan toi tai khoan (moi nhat truoc). */
    List<TransactionRecord> history(AccountRef account, int limit);

    /** Giao dich gan nhat cua mot nguoi choi (vi + ngan hang). */
    List<TransactionRecord> playerHistory(String playerName, int limit);

    /** Mot dong lich su giao dich. */
    record TransactionRecord(String transactionId,
                             String type,
                             String taxCategory,
                             String reason,
                             String sourceAccount,
                             String targetAccount,
                             BigDecimal amount,
                             BigDecimal taxAmount,
                             BigDecimal finalAmount,
                             String currency,
                             String idempotencyKey,
                             String actor,
                             String metadata,
                             long createdAt) {
    }
}
