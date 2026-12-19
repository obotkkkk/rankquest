package com.rankquest.auctionhouse;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.TaxCategory;

import java.math.BigDecimal;
import java.util.function.Consumer;

/**
 * EconomyCoreApi adapter (spec VI) - KHONG tao he thong Point rieng.
 *
 * <p>Mua: buyer -> seller (player-to-player), taxCategory theo config (mac dinh auction_fee),
 * taxSide=receiver (nguoi ban nhan tien rong). Thu tu dong routing theo Core (quy server/burn).
 * Phi dang ban: seller -> quy server, category NONE (phi dich vu).
 * Toan bo deu idempotent qua idempotencyKey - khong thanh toan 2 lan.</p>
 */
public final class AhEconomy {

    private AhEconomy() {}

    public record PayResult(boolean ok, boolean replay, String error, String transactionId,
                            BigDecimal taxAmount, BigDecimal netToSeller) {
        public static PayResult fail(String error) {
            return new PayResult(false, false, error, null, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    private static boolean serviceReady() {
        return RankQuestAPI.isServiceReady() && RankQuestAPI.database().isReady();
    }

    /** Chuyen tien mua hang: buyer tra price, seller nhan net, thue routing theo Core. */
    public static void payForListing(String buyerName, String sellerName, BigDecimal price,
                                     String idempotencyKey, String listingId, String itemId,
                                     Consumer<PayResult> callback) {
        if (!serviceReady()) {
            callback.accept(PayResult.fail("Hệ thống kinh tế chưa sẵn sàng"));
            return;
        }
        String category = TaxCategory.normalize(AhState.config().transaction_tax_category);
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(buyerName))
                .to(AccountRef.playerWallet(sellerName))
                .amount(price)
                .type(TransactionType.AUCTION)
                .taxCategory(category)
                .taxSide("receiver")
                .reason("auction-purchase:" + listingId)
                .idempotencyKey(idempotencyKey)
                .actor(buyerName)
                .meta("module", "auctionhouse")
                .meta("listing_id", listingId)
                .meta("item", itemId)
                .build();
        RankQuestAPI.transactions().executeAsync(request, result -> {
            if (!result.ok()) {
                callback.accept(PayResult.fail(result.error() == null ? "Giao dịch thất bại" : result.error()));
                return;
            }
            BigDecimal net = result.receivedByTarget() == null ? price : result.receivedByTarget();
            callback.accept(new PayResult(true, result.replay(), null, result.transactionId(),
                    result.taxAmount(), net));
        });
    }

    /** Thu phi dang ban truoc khi tao listing (idempotent theo listingId). */
    public static void chargeListingFee(String sellerName, BigDecimal fee, String listingId,
                                        Consumer<PayResult> callback) {
        if (fee.signum() <= 0) {
            callback.accept(new PayResult(true, false, null, null, BigDecimal.ZERO, BigDecimal.ZERO));
            return;
        }
        if (!serviceReady()) {
            callback.accept(PayResult.fail("Hệ thống kinh tế chưa sẵn sàng"));
            return;
        }
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(sellerName))
                .to(AccountRef.serverTreasury())
                .amount(fee)
                .type(TransactionType.FEE)
                .taxCategory(TaxCategory.NONE)
                .reason("auction-fee:" + listingId)
                .idempotencyKey(AhEngine.feeKey(listingId))
                .actor(sellerName)
                .meta("module", "auctionhouse")
                .build();
        RankQuestAPI.transactions().executeAsync(request, result -> {
            if (!result.ok()) {
                callback.accept(PayResult.fail(result.error() == null ? "Không trả đủ phí đăng bán" : result.error()));
                return;
            }
            callback.accept(new PayResult(true, result.replay(), null, result.transactionId(),
                    BigDecimal.ZERO, BigDecimal.ZERO));
        });
    }

    /** Khoan thanh toan that bai -> ghi vao hang doi, retry khi nguoi ban online (spec VI.3). */
    public static BigDecimal balanceOf(String playerName) {
        if (!serviceReady()) return BigDecimal.ZERO;
        try {
            var balance = RankQuestAPI.economyService().getBalance(AccountRef.playerWallet(playerName));
            return balance == null ? BigDecimal.ZERO : balance;
        } catch (RuntimeException e) {
            return BigDecimal.ZERO;
        }
    }
}
