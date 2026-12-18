package com.rankquest.taixiu;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Cổng thuế Tài Xỉu dùng Core TaxService.
 *
 * <p>Chỉ đánh thuế <b>lợi nhuận ròng</b>:</p>
 * <pre>
 * taxableAmount = max(0, payout - originalStake)
 * tax           = taxableAmount * thuế suất (0,5%)
 * </pre>
 *
 * <p>Người thua không đóng thuế, tiền gốc cược không bị đánh thuế. Thuế do người nhận
 * (người thắng) chịu, được ghi vào sổ cái Core kèm phân bổ quỹ server/burn.</p>
 */
final class CoreTaxPort implements TaxPort {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public long taxOnWin(long stake, long grossPayout, String playerName) {
        if (!RankQuestAPI.isServiceReady() || playerName == null || playerName.isBlank()) {
            return 0L;
        }
        BigDecimal taxable = BigDecimal.valueOf(Math.max(0L, grossPayout - stake));
        if (taxable.signum() <= 0) {
            return 0L;
        }
        try {
            TaxResult tax = RankQuestAPI.taxes().calculate(new TaxContext(
                    TaxCategory.TX_TAX, taxable, 1, AccountRef.playerWallet(playerName),
                    AccountRef.serverTreasury(), TransactionType.TAX_TRANSACTION, playerName,
                    Map.of("income_source", IncomeSource.TX_WIN)));
            if (!tax.applied() || tax.taxAmount().signum() <= 0) {
                return 0L;
            }
            return tax.taxAmount().setScale(0, java.math.RoundingMode.HALF_UP).longValue();
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] Tai Xiu khong tinh duoc thue cho {}: {}", playerName,
                    e.toString());
            return 0L;
        }
    }

    @Override
    public void collect(long sessionId, String playerName, long stake, long grossPayout, long tax) {
        if (tax <= 0 || !RankQuestAPI.isServiceReady() || playerName == null) {
            return;
        }
        String key = NameKey.of(playerName);
        // Thuế được trừ ngay từ tiền thắng nên ở đây chỉ ghi sổ: chuyển thuế từ ví
        // người chơi (vừa nhận tiền thắng) sang quỹ thuế với đúng idempotency key.
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(key))
                .amount(BigDecimal.ZERO)
                .precomputedTax(BigDecimal.valueOf(tax))
                .type(TransactionType.TAX_TRANSACTION)
                .taxCategory(TaxCategory.TX_TAX)
                .reason("taixiu.tax")
                .idempotencyKey("taixiu:tax:" + sessionId + ":" + key)
                .actor("taixiu")
                .meta("income_source", IncomeSource.TX_WIN)
                .meta("taixiu.stake", String.valueOf(stake))
                .meta("taixiu.gross", String.valueOf(grossPayout))
                .meta("tax_base", String.valueOf(Math.max(0L, grossPayout - stake)))
                .build();
        RankQuestAPI.transactions().executeAsync(request, result -> {
            if (result == null || !result.ok()) {
                LOGGER.warn("[RankQuest] Tai Xiu khong ghi duoc thue phien {} cua {}: {}", sessionId,
                        key, result == null ? "null" : result.error());
            }
        });
    }
}
