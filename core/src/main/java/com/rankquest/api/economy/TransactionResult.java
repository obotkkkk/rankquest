package com.rankquest.api.economy;

import java.math.BigDecimal;

/**
 * Ket qua cua mot giao dich (ke ca khi bi tu choi).
 *
 * @param ok            giao dich thanh cong
 * @param replay        ket qua duoc tra lai tu idempotency key (khong chay lai)
 * @param transactionId ma giao dich
 * @param originalAmount so tien goc (chua thue)
 * @param taxAmount     thue da thu
 * @param paidBySource  so tien nguon thuc tra = original + thue (neu thue do nguon chiu)
 * @param receivedByTarget so tien dich thuc nhan = original - thue (neu thue do dich chiu)
 * @param finalAmount   so tien chuyen giua 2 ben theo huong cua giao dich
 * @param sourceBefore  so du nguon truoc giao dich (null neu he thong in tien)
 * @param sourceAfter   so du nguon sau giao dich
 * @param targetBefore  so du dich truoc giao dich
 * @param targetAfter   so du dich sau giao dich
 * @param taxApplied    co thu thue hay khong
 * @param error         ly do that bai (null neu thanh cong)
 */
public record TransactionResult(boolean ok,
                                boolean replay,
                                String transactionId,
                                BigDecimal originalAmount,
                                BigDecimal taxAmount,
                                BigDecimal paidBySource,
                                BigDecimal receivedByTarget,
                                BigDecimal finalAmount,
                                BigDecimal sourceBefore,
                                BigDecimal sourceAfter,
                                BigDecimal targetBefore,
                                BigDecimal targetAfter,
                                boolean taxApplied,
                                String error) {

    public static TransactionResult fail(String transactionId, BigDecimal amount, String error) {
        BigDecimal zero = BigDecimal.ZERO;
        return new TransactionResult(false, false, transactionId, amount, zero, zero, zero, zero,
                null, null, null, null, false, error);
    }

    public boolean taxCharged() {
        return ok && taxApplied && taxAmount.signum() > 0;
    }
}
