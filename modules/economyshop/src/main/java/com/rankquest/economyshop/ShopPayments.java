package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxResult;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.util.function.Consumer;

/**
 * Cau noi Shop <-> Core: moi giao dich mua/ban deu di qua TransactionService cua Core
 * (thue, lich su, idempotency, atomic). Gia mua/ban goc trong shop.json KHONG doi;
 * thue la lop doc lap nam tren gia goc.
 *
 * <p>Thu tu mot lan mua: validate -> tinh gia -> tinh thue (TaxService) ->
 * BeforeShopPurchaseEvent -> tru tien nguoi mua, cong quy may chu, cong quy thue ->
 * ghi lich su -> ShopPurchaseEvent. Ban hang di nguoc lai (nguoi ban nhan tien sau thue).</p>
 *
 * <p>Neu Core cu (khong co service tap trung), tu dong quay ve API kinh te cu de
 * khong pha vo tuong thich.</p>
 */
public final class ShopPayments {

    private ShopPayments() {
    }

    /** Ket qua mot giao dich shop (da gom thue). */
    public record ShopResult(boolean ok, boolean legacy, String error, String transactionId,
                             BigDecimal baseAmount, BigDecimal taxAmount,
                             BigDecimal paidByBuyer, BigDecimal receivedBySeller,
                             BigDecimal taxReduction, java.util.List<String> taxModifiers) {

        public ShopResult {
            taxReduction = taxReduction == null ? BigDecimal.ZERO : taxReduction;
            taxModifiers = taxModifiers == null ? java.util.List.of()
                    : java.util.List.copyOf(taxModifiers);
        }

        /** Tuong thich nguoc: ket qua khong co thong tin Pet. */
        public ShopResult(boolean ok, boolean legacy, String error, String transactionId,
                          BigDecimal baseAmount, BigDecimal taxAmount, BigDecimal paidByBuyer,
                          BigDecimal receivedBySeller) {
            this(ok, legacy, error, transactionId, baseAmount, taxAmount, paidByBuyer,
                    receivedBySeller, BigDecimal.ZERO, java.util.List.of());
        }

        /** Co Pet/Modifier giam thue hay khong. */
        public boolean taxReduced() {
            return taxReduction.signum() > 0;
        }

        static ShopResult fail(String error) {
            return new ShopResult(false, false, error, null, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    // ---------------- mua ----------------

    public static void buyAsync(ServerPlayer player, String itemId, int quantity, BigDecimal baseAmount,
                                String idempotencyKey, Consumer<ShopResult> callback) {
        String name = player.getName().getString();
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            callback.accept(ShopResult.fail("Hệ thống kinh tế chưa sẵn sàng."));
            return;
        }
        if (!RankQuestAPI.isServiceReady()) {
            legacyBuy(name, baseAmount, idempotencyKey, callback);
            return;
        }
        RankQuestAPI.scheduler().onDbThread("economyshop.tax.preview", () -> {
            TaxResult tax = RankQuestAPI.taxes().calculate(new TaxContext(TaxCategory.SHOP_BUY,
                    baseAmount, quantity, AccountRef.playerWallet(name), AccountRef.serverTreasury(),
                    TransactionType.SHOP_BUY, name, java.util.Map.of("item", itemId)));
            RankQuestAPI.scheduler().onServerThread(() -> {
                if (tax.taxAmount().signum() > 0 || tax.exempt()) {
                    // tax preview chi de hien thi; giao dich se tinh lai server-authoritative
                }
                CoreEvents.BeforeShopPurchaseEvent pre = RankQuestAPI.events().post(
                        new CoreEvents.BeforeShopPurchaseEvent(name, itemId, quantity, baseAmount,
                                tax.taxAmount()));
                if (pre.cancelled()) {
                    callback.accept(ShopResult.fail(pre.reason() == null
                            ? "Giao dịch bị huỷ" : pre.reason()));
                    return;
                }
                TransactionRequest request = TransactionRequest.builder()
                        .from(AccountRef.playerWallet(name))
                        .to(AccountRef.serverTreasury())
                        .amount(baseAmount)
                        .quantity(quantity)
                        .type(TransactionType.SHOP_BUY)
                        .taxCategory(TaxCategory.SHOP_BUY)
                        .reason(SellCommands.REASON_BUY)
                        .idempotencyKey(idempotencyKey)
                        .actor(name)
                        .meta("item", itemId)
                        .meta("quantity", Integer.toString(quantity))
                        .build();
                RankQuestAPI.transactions().executeAsync(request, result -> {
                    if (!result.ok()) {
                        callback.accept(ShopResult.fail(result.error()));
                        return;
                    }
                    ShopPricing.onBuy(itemId, quantity); // giá tăng dần khi mua nhiều
                    if (result.taxCharged()) {
                        RankQuestAPI.events().post(new CoreEvents.ShopPurchaseEvent(name, itemId,
                                quantity, baseAmount, result.taxAmount(), result.transactionId()));
                    } else {
                        RankQuestAPI.events().post(new CoreEvents.ShopPurchaseEvent(name, itemId,
                                quantity, baseAmount, BigDecimal.ZERO, result.transactionId()));
                    }
                    callback.accept(new ShopResult(true, false, null, result.transactionId(),
                            baseAmount, result.taxAmount(), result.paidBySource(),
                            result.receivedByTarget(), result.taxReduction(),
                            result.modifierSources()));
                });
            });
        });
    }

    private static void legacyBuy(String name, BigDecimal baseAmount, String idempotencyKey,
                                  Consumer<ShopResult> callback) {
        RankQuestAPI.database().async("economyshop.buy.legacy", () -> {
            var result = RankQuestAPI.economy().subtractDecimalSync(name, baseAmount,
                    SellCommands.REASON_BUY, idempotencyKey, name);
            var server = RankQuestAPI.server();
            Runnable reply = () -> callback.accept(result.ok()
                    ? new ShopResult(true, true, null, null, baseAmount, BigDecimal.ZERO,
                    baseAmount, baseAmount)
                    : ShopResult.fail(result.error()));
            if (server != null) {
                server.execute(reply);
            } else {
                reply.run();
            }
        });
    }

    // ---------------- ban ----------------

    public static void sellAsync(ServerPlayer player, String itemLabel, int quantity,
                                 BigDecimal baseAmount, String idempotencyKey,
                                 Consumer<ShopResult> callback) {
        String name = player.getName().getString();
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            callback.accept(ShopResult.fail("Hệ thống kinh tế chưa sẵn sàng."));
            return;
        }
        if (!RankQuestAPI.isServiceReady()) {
            legacySell(name, baseAmount, idempotencyKey, callback);
            return;
        }
        RankQuestAPI.scheduler().onDbThread("economyshop.tax.preview", () -> {
            TaxResult tax = RankQuestAPI.taxes().calculate(new TaxContext(TaxCategory.SHOP_SELL,
                    baseAmount, quantity, null, AccountRef.playerWallet(name),
                    TransactionType.SHOP_SELL, name, java.util.Map.of("item", itemLabel)));
            BigDecimal taxAmount = tax.taxAmount();
            BigDecimal net = baseAmount.subtract(taxAmount).max(BigDecimal.ZERO);
            RankQuestAPI.scheduler().onServerThread(() -> {
                CoreEvents.BeforeShopSellEvent pre = RankQuestAPI.events().post(
                        new CoreEvents.BeforeShopSellEvent(name, itemLabel, quantity, baseAmount,
                                taxAmount));
                if (pre.cancelled()) {
                    callback.accept(ShopResult.fail(pre.reason() == null
                            ? "Giao dịch bị huỷ" : pre.reason()));
                    return;
                }
                // Ban do cho shop: tien duoc "in" ra (he thong tra), thue vao quy thue.
                TransactionRequest request = TransactionRequest.builder()
                        .to(AccountRef.playerWallet(name))
                        .amount(baseAmount)
                        .quantity(quantity)
                        .type(TransactionType.SHOP_SELL)
                        .taxCategory(TaxCategory.SHOP_SELL)
                        .taxSide("receiver")
                        .reason(SellCommands.REASON_SELL)
                        .idempotencyKey(idempotencyKey)
                        .actor(name)
                        .meta("item", itemLabel)
                        .meta("quantity", Integer.toString(quantity))
                        .build();
                RankQuestAPI.transactions().executeAsync(request, result -> {
                    if (!result.ok()) {
                        callback.accept(ShopResult.fail(result.error()));
                        return;
                    }
                    RankQuestAPI.events().post(new CoreEvents.ShopSellEvent(name, itemLabel,
                            quantity, baseAmount, result.taxAmount(), result.transactionId()));
                    callback.accept(new ShopResult(true, false, null, result.transactionId(),
                            baseAmount, result.taxAmount(), BigDecimal.ZERO, net,
                            result.taxReduction(), result.modifierSources()));
                });
            });
        });
    }

    private static void legacySell(String name, BigDecimal baseAmount, String idempotencyKey,
                                   Consumer<ShopResult> callback) {
        RankQuestAPI.database().async("economyshop.sell.legacy", () -> {
            var result = RankQuestAPI.economy().addDecimalSync(name, baseAmount,
                    SellCommands.REASON_SELL, idempotencyKey, name);
            var server = RankQuestAPI.server();
            Runnable reply = () -> callback.accept(result.ok()
                    ? new ShopResult(true, true, null, null, baseAmount, BigDecimal.ZERO,
                    baseAmount, baseAmount)
                    : ShopResult.fail(result.error()));
            if (server != null) {
                server.execute(reply);
            } else {
                reply.run();
            }
        });
    }

    // ---------------- hoan tien ----------------

    /** Hoan lai dung so tien da thu (gom ca thue) tu quy may chu cho nguoi choi. */
    public static void refundAsync(String playerName, BigDecimal chargedAmount, String idempotencyKey,
                                   Consumer<ShopResult> callback) {
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            callback.accept(ShopResult.fail("Hệ thống kinh tế chưa sẵn sàng."));
            return;
        }
        if (!RankQuestAPI.isServiceReady() || chargedAmount.signum() <= 0) {
            RankQuestAPI.database().async("economyshop.refund.legacy", () -> {
                var result = RankQuestAPI.economy().addDecimalSync(playerName, chargedAmount,
                        SellCommands.REASON_REFUND, idempotencyKey, "system");
                var server = RankQuestAPI.server();
                Runnable reply = () -> callback.accept(result.ok()
                        ? new ShopResult(true, true, null, null, chargedAmount, BigDecimal.ZERO,
                        chargedAmount, chargedAmount)
                        : ShopResult.fail(result.error()));
                if (server != null) {
                    server.execute(reply);
                } else {
                    reply.run();
                }
            });
            return;
        }
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.serverTreasury())
                .to(AccountRef.playerWallet(playerName))
                .amount(chargedAmount)
                .type(TransactionType.SHOP_REFUND)
                .taxCategory(TaxCategory.NONE)
                .reason(SellCommands.REASON_REFUND)
                .idempotencyKey(idempotencyKey)
                .actor("system")
                .build();
        RankQuestAPI.transactions().executeAsync(request, result -> callback.accept(result.ok()
                ? new ShopResult(true, false, null, result.transactionId(), chargedAmount,
                BigDecimal.ZERO, chargedAmount, chargedAmount)
                : ShopResult.fail(result.error())));
    }

    /** Tong tien nguoi mua phai tra (gia goc + thue), dung de hien thi truoc khi mua. */
    public static BigDecimal expectedBuyTotal(String playerName, String itemId, int quantity,
                                              BigDecimal baseAmount) {
        if (!RankQuestAPI.isServiceReady()) {
            return baseAmount;
        }
        TaxResult tax = RankQuestAPI.taxes().calculate(new TaxContext(TaxCategory.SHOP_BUY,
                baseAmount, quantity, AccountRef.playerWallet(playerName),
                AccountRef.serverTreasury(), TransactionType.SHOP_BUY, playerName,
                java.util.Map.of("item", itemId)));
        return tax.finalAmount();
    }

    /** Tien nguoi ban thuc nhan sau thue. */
    public static BigDecimal expectedSellNet(String playerName, String itemLabel, int quantity,
                                             BigDecimal baseAmount) {
        if (!RankQuestAPI.isServiceReady()) {
            return baseAmount;
        }
        TaxResult tax = RankQuestAPI.taxes().calculate(new TaxContext(TaxCategory.SHOP_SELL,
                baseAmount, quantity, null, AccountRef.playerWallet(playerName),
                TransactionType.SHOP_SELL, playerName, java.util.Map.of("item", itemLabel)));
        return tax.finalAmount();
    }

    /** Thue phai tra them khi mua (0 neu thue tat). */
    public static BigDecimal buyTax(String playerName, String itemId, int quantity,
                                    BigDecimal baseAmount) {
        return expectedBuyTotal(playerName, itemId, quantity, baseAmount).subtract(baseAmount);
    }

    /** Tien thue bi tru khi ban (0 neu thue tat). */
    public static BigDecimal sellTax(String playerName, String itemLabel, int quantity,
                                     BigDecimal baseAmount) {
        return baseAmount.subtract(expectedSellNet(playerName, itemLabel, quantity, baseAmount));
    }
}
