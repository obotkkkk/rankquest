package com.rankquest.api.economy;

import java.math.BigDecimal;
import java.util.List;

/**
 * Ket qua cua mot giao dich (ke ca khi bi tu choi).
 *
 * @param ok               giao dich thanh cong
 * @param replay           ket qua duoc tra lai tu idempotency key (khong chay lai)
 * @param transactionId    ma giao dich
 * @param originalAmount   so tien goc (chua thue)
 * @param taxAmount        thue THUC THU (sau khi Pet/Modifier giam)
 * @param paidBySource     so tien nguon thuc tra = original + thue (neu thue do nguon chiu)
 * @param receivedByTarget so tien dich thuc nhan = original - thue (neu thue do dich chiu)
 * @param finalAmount      so tien chuyen giua 2 ben theo huong cua giao dich
 * @param sourceBefore     so du nguon truoc giao dich (null neu he thong in tien)
 * @param sourceAfter      so du nguon sau giao dich
 * @param targetBefore     so du dich truoc giao dich
 * @param targetAfter      so du dich sau giao dich
 * @param taxApplied       co thu thue hay khong
 * @param error            ly do that bai (null neu thanh cong)
 * @param taxOriginal      thue goc truoc khi Pet giam
 * @param taxReduction     thue duoc Pet/Modifier giam
 * @param modifierSources  modifier da giam thue
 * @param taxServerBank    phan thue vao quy server
 * @param taxBurn          phan thue da burn
 * @param incomeSource     nguon thu nhap (IncomeSource), co the null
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
                                String error,
                                BigDecimal taxOriginal,
                                BigDecimal taxReduction,
                                List<String> modifierSources,
                                BigDecimal taxServerBank,
                                BigDecimal taxBurn,
                                String incomeSource) {

    public TransactionResult {
        originalAmount = originalAmount == null ? BigDecimal.ZERO : originalAmount;
        taxAmount = taxAmount == null ? BigDecimal.ZERO : taxAmount;
        paidBySource = paidBySource == null ? BigDecimal.ZERO : paidBySource;
        receivedByTarget = receivedByTarget == null ? BigDecimal.ZERO : receivedByTarget;
        finalAmount = finalAmount == null ? BigDecimal.ZERO : finalAmount;
        taxOriginal = taxOriginal == null ? taxAmount : taxOriginal;
        taxReduction = taxReduction == null ? BigDecimal.ZERO : taxReduction;
        modifierSources = modifierSources == null ? List.of() : List.copyOf(modifierSources);
        taxServerBank = taxServerBank == null ? BigDecimal.ZERO : taxServerBank;
        taxBurn = taxBurn == null ? BigDecimal.ZERO : taxBurn;
    }

    /** Tuong thich nguoc: ket qua khong co thong tin Pet/routing. */
    public TransactionResult(boolean ok, boolean replay, String transactionId,
                             BigDecimal originalAmount, BigDecimal taxAmount,
                             BigDecimal paidBySource, BigDecimal receivedByTarget,
                             BigDecimal finalAmount, BigDecimal sourceBefore, BigDecimal sourceAfter,
                             BigDecimal targetBefore, BigDecimal targetAfter, boolean taxApplied,
                             String error) {
        this(ok, replay, transactionId, originalAmount, taxAmount, paidBySource, receivedByTarget,
                finalAmount, sourceBefore, sourceAfter, targetBefore, targetAfter, taxApplied,
                error, taxAmount, BigDecimal.ZERO, List.of(), BigDecimal.ZERO, BigDecimal.ZERO,
                null);
    }

    public static TransactionResult fail(String transactionId, BigDecimal amount, String error) {
        BigDecimal zero = BigDecimal.ZERO;
        return new TransactionResult(false, false, transactionId, amount, zero, zero, zero, zero,
                null, null, null, null, false, error, zero, zero, List.of(), zero, zero, null);
    }

    public boolean taxCharged() {
        return ok && taxApplied && taxAmount.signum() > 0;
    }

    /** Co Pet/Modifier giam thue hay khong. */
    public boolean taxReduced() {
        return taxReduction.signum() > 0;
    }
}
