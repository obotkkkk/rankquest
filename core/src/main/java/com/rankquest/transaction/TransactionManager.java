package com.rankquest.transaction;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionService;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.scheduler.SchedulerService;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.RoutingPolicy;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.api.tax.TaxRouting;
import com.rankquest.api.tax.TaxService;
import com.rankquest.api.tax.TaxSide;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.storage.TransactionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Giao dich tap trung: tinh thue, kiem tra so du, ghi so cai va lich su trong MOT
 * transaction SQLite, chong trung idempotency key, khong the thu thue 2 lan.
 *
 * <p>Thu tu:</p>
 * <ol>
 *   <li>validate request + idempotency replay</li>
 *   <li>BeforeTransactionEvent (co the huy)</li>
 *   <li>TaxService.calculate (co Pet modifier)</li>
 *   <li>kiem tra so du nguon</li>
 *   <li>ghi: nguon -, dich +, quy thue +, phan bo sang quy server / burn</li>
 *   <li>ghi core_transactions + core_tax_history (day du thue goc / giam / thuc thu)</li>
 *   <li>commit -&gt; phat event hoan tat / that bai</li>
 * </ol>
 */
public final class TransactionManager implements TransactionService {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private final DatabaseManager db;
    private final AccountStore accounts;
    private final TransactionStore store;
    private final TaxService taxes;
    private final EventBus events;
    private final SchedulerService scheduler;
    private final String currencyId;

    public TransactionManager(DatabaseManager db, EconomyManager economy, ServerBankManager bank,
                              TaxService taxes, EventBus events, SchedulerService scheduler,
                              String currencyId) {
        this.db = db;
        this.accounts = new AccountStore(db, economy, bank);
        this.store = new TransactionStore(db);
        this.taxes = taxes;
        this.events = events;
        this.scheduler = scheduler;
        this.currencyId = currencyId == null ? "point" : currencyId;
    }

    // ---------------- API ----------------

    @Override
    public TransactionResult execute(TransactionRequest request) {
        if (request == null) {
            return TransactionResult.fail("tx-none", BigDecimal.ZERO, "Yêu cầu giao dịch rỗng");
        }
        boolean taxOnly = request.precomputedTax() != null
                && request.precomputedTax().signum() > 0;
        if (request.amount() == null || (request.amount().signum() <= 0 && !taxOnly)) {
            TransactionResult result = TransactionResult.fail(request.transactionId(),
                    request.amount() == null ? BigDecimal.ZERO : request.amount(),
                    "Số tiền giao dịch phải lớn hơn 0");
            events.post(new CoreEvents.TransactionFailedEvent(request, result.error()));
            return result;
        }
        if (!db.isReady()) {
            TransactionResult result = TransactionResult.fail(request.transactionId(),
                    request.amount(), "Cơ sở dữ liệu chưa sẵn sàng");
            events.post(new CoreEvents.TransactionFailedEvent(request, result.error()));
            return result;
        }
        TransactionResult result;
        try {
            result = db.inTransaction(() -> run(request));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] giao dịch {} lỗi: {}", request.transactionId(), e.toString());
            result = TransactionResult.fail(request.transactionId(), request.amount(),
                    "Lỗi cơ sở dữ liệu, giao dịch đã huỷ");
        }
        announce(request, result);
        return result;
    }

    @Override
    public void executeAsync(TransactionRequest request, Consumer<TransactionResult> callback) {
        if (request == null) {
            if (callback != null) {
                callback.accept(TransactionResult.fail("tx-none", BigDecimal.ZERO, "Yêu cầu rỗng"));
            }
            return;
        }
        db.async("core.transaction", () -> {
            TransactionResult result = execute(request);
            if (callback != null) {
                scheduler.onServerThread(() -> callback.accept(result));
            }
        });
    }

    @Override
    public Optional<TransactionRecord> getTransaction(String transactionId) {
        if (transactionId == null || transactionId.isBlank()) {
            return Optional.empty();
        }
        try {
            return db.sync(() -> Optional.ofNullable(store.find(db.connection(), transactionId)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public List<TransactionRecord> history(AccountRef account, int limit) {
        if (account == null) {
            return List.of();
        }
        try {
            return db.sync(() -> store.list(db.connection(), account.key(), limit));
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] không đọc được lịch sử giao dịch: {}", e.toString());
            return List.of();
        }
    }

    @Override
    public List<TransactionRecord> playerHistory(String playerName, int limit) {
        try {
            AccountRef wallet = AccountRef.playerWallet(playerName);
            return history(wallet, limit);
        } catch (IllegalArgumentException e) {
            return List.of();
        }
    }

    // ---------------- noi bo ----------------

    private TransactionResult run(TransactionRequest request) throws Exception {
        if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank()) {
            TransactionRecord existing = store.findByIdempotencyKey(db.connection(),
                    request.idempotencyKey());
            if (existing != null) {
                return replay(existing);
            }
        }
        CoreEvents.BeforeTransactionEvent pre = events.post(
                new CoreEvents.BeforeTransactionEvent(request));
        if (pre.cancelled()) {
            return TransactionResult.fail(request.transactionId(), request.amount(),
                    pre.reason() == null ? "Giao dịch bị huỷ" : pre.reason());
        }

        String playerName = playerOf(request);
        String incomeSource = request.metadata() == null ? null
                : request.metadata().get("income_source");
        TaxContext ctx = new TaxContext(
                request.taxCategory() == null ? "none" : request.taxCategory(),
                request.amount(), request.quantity(), request.source(), request.target(),
                request.type(), playerName, withIncomeSource(request.metadata(), incomeSource));
        TaxResult tax;
        if (request.precomputedTax() != null) {
            // Thue da tinh san (TNCN dinh ky): khong tinh lai, chi phan bo + ghi so cai.
            // Thue goc / phan Pet giam duoc mang theo qua metadata de so cai day du.
            BigDecimal precomputed = request.precomputedTax();
            BigDecimal original = metadataDecimal(request.metadata(), "tax_original", precomputed);
            BigDecimal reduction = metadataDecimal(request.metadata(), "tax_reduction",
                    BigDecimal.ZERO);
            List<String> modifiers = metadataList(request.metadata(), "tax_modifiers");
            tax = new TaxResult(ctx.category(), request.amount(), BigDecimal.ZERO,
                    com.rankquest.api.tax.TaxMode.FIXED, TaxSide.PAYER, precomputed,
                    request.amount().add(precomputed), precomputed.signum() > 0, false, null,
                    original, reduction, modifiers, incomeSource);
        } else {
            tax = taxes.calculate(ctx);
        }
        TaxSide side = request.taxSideOverride() == null
                ? tax.side() : TaxSide.parse(request.taxSideOverride());
        BigDecimal taxAmount = side == TaxSide.NONE || !tax.applied()
                ? BigDecimal.ZERO : tax.taxAmount();
        BigDecimal paidBySource = request.amount()
                .add(side == TaxSide.PAYER ? taxAmount : BigDecimal.ZERO);
        BigDecimal receivedByTarget = request.amount()
                .subtract(side == TaxSide.RECEIVER ? taxAmount : BigDecimal.ZERO);
        if (receivedByTarget.signum() < 0) {
            return TransactionResult.fail(request.transactionId(), request.amount(),
                    "Thuế lớn hơn số tiền giao dịch");
        }

        BigDecimal sourceBefore = null;
        BigDecimal targetBefore = null;
        if (request.source() != null) {
            sourceBefore = accounts.read(db.connection(), request.source());
            if (sourceBefore.compareTo(paidBySource) < 0) {
                return TransactionResult.fail(request.transactionId(), request.amount(),
                        "Số dư không đủ (cần " + paidBySource.toPlainString() + ", hiện có "
                                + sourceBefore.toPlainString() + ")");
            }
        }
        if (request.target() != null) {
            targetBefore = accounts.read(db.connection(), request.target());
        }

        String idem = request.idempotencyKey();
        BigDecimal sourceAfter = sourceBefore;
        if (request.source() != null) {
            String sourceIdem = idem == null || idem.isBlank() ? null : idem + ":out";
            BigDecimal applied = accounts.applyDelta(db.connection(), request.source(),
                    paidBySource.negate(), request.reason(), sourceIdem, request.actor());
            if (applied == null) {
                return TransactionResult.fail(request.transactionId(), request.amount(),
                        "Số dư không đủ");
            }
            sourceAfter = applied;
        }
        BigDecimal targetAfter = targetBefore;
        if (request.target() != null) {
            String targetIdem = idem == null || idem.isBlank() ? null : idem + ":in";
            BigDecimal applied = accounts.applyDelta(db.connection(), request.target(),
                    receivedByTarget, request.reason(), targetIdem, request.actor());
            if (applied == null) {
                throw new IllegalStateException("Không ghi được tài khoản nhận");
            }
            targetAfter = applied;
        }
        TaxRouting routed = new TaxRouting(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        if (taxAmount.signum() > 0) {
            AccountRef treasury = AccountRef.taxTreasury();
            String taxIdem = idem == null || idem.isBlank() ? null : idem + ":tax";
            BigDecimal taxAfter = accounts.applyDelta(db.connection(), treasury, taxAmount,
                    "tax:" + ctx.category(), taxIdem, request.actor());
            if (taxAfter == null) {
                throw new IllegalStateException("Không ghi được quỹ thuế");
            }
            routed = routeTax(request, ctx, taxAmount, idem);
            store.insertTaxDetailed(db.connection(), request.transactionId(), ctx.category(),
                    playerName, incomeSource, request.amount(), tax.rate(),
                    tax.originalTaxAmount(), tax.reductionAmount(), taxAmount, false, null,
                    routed.serverBank(), routed.burn(), tax.modifierSources(),
                    request.source() == null ? refKey(request.target()) : refKey(request.source()),
                    System.currentTimeMillis());
        } else if (tax.exempt()) {
            store.insertTaxDetailed(db.connection(), request.transactionId(), ctx.category(),
                    playerName, incomeSource, request.amount(), BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, true, tax.exemptionReason(), BigDecimal.ZERO,
                    BigDecimal.ZERO, List.of(),
                    refKey(request.source() == null ? request.target() : request.source()),
                    System.currentTimeMillis());
        }

        long now = System.currentTimeMillis();
        store.insertFull(db.connection(), request.transactionId(), request.type(),
                ctx.category(), request.reason(), refKey(request.source()), refKey(request.target()),
                request.amount(), taxAmount, receivedByTarget, sourceBefore, sourceAfter,
                targetBefore, targetAfter, currencyId, idem, request.actor(),
                encodeMetadata(request.metadata()), now, tax.originalTaxAmount(),
                tax.reductionAmount(), routed.serverBank(), routed.burn(), tax.modifierSources(),
                incomeSource);

        return new TransactionResult(true, false, request.transactionId(), request.amount(),
                taxAmount, paidBySource, receivedByTarget,
                side == TaxSide.RECEIVER ? receivedByTarget : paidBySource,
                sourceBefore, sourceAfter, targetBefore, targetAfter,
                taxAmount.signum() > 0, null, tax.originalTaxAmount(), tax.reductionAmount(),
                tax.modifierSources(), routed.serverBank(), routed.burn(), incomeSource);
    }

    /** Phan bo thue THUC THU vao quy server / burn (khong dung thue goc). */
    private TaxRouting routeTax(TransactionRequest request, TaxContext ctx, BigDecimal taxAmount,
                                String idem) throws Exception {
        RoutingPolicy routing = taxes.routing();
        TaxRouting routed = routing == null ? TaxRouting.allToBank(taxAmount)
                : routing.route(ctx.category(), taxAmount);
        AccountRef treasury = AccountRef.taxTreasury();
        if (routed.serverBank().signum() > 0) {
            String bankIdem = idem == null || idem.isBlank() ? null : idem + ":tax:bank";
            accounts.applyDelta(db.connection(), treasury, routed.serverBank().negate(),
                    "tax:route:bank", bankIdem, request.actor());
            accounts.applyDelta(db.connection(), AccountRef.serverTreasury(), routed.serverBank(),
                    "tax:route:bank", bankIdem == null ? null : bankIdem + ":in", request.actor());
        }
        if (routed.burn().signum() > 0) {
            String burnIdem = idem == null || idem.isBlank() ? null : idem + ":tax:burn";
            accounts.applyDelta(db.connection(), treasury, routed.burn().negate(),
                    "tax:route:burn", burnIdem, request.actor());
        }
        return routed;
    }

    private TransactionResult replay(TransactionRecord existing) {
        BigDecimal amount = existing.amount();
        BigDecimal tax = existing.taxAmount();
        BigDecimal finalAmount = existing.finalAmount();
        return new TransactionResult(true, true, existing.transactionId(), amount, tax,
                amount.add(tax), finalAmount.subtract(tax), finalAmount,
                null, null, null, null, tax.signum() > 0, null, tax, BigDecimal.ZERO, List.of(),
                BigDecimal.ZERO, BigDecimal.ZERO, null);
    }

    private void announce(TransactionRequest request, TransactionResult result) {
        if (result.ok()) {
            events.post(new CoreEvents.TransactionCompletedEvent(result.transactionId(),
                    request.type(), request.taxCategory(), request.source(), request.target(),
                    result.originalAmount(),
                    result.taxAmount(), System.currentTimeMillis()));
            postBalance(request.source(), result.sourceBefore(), result.sourceAfter(), request);
            postBalance(request.target(), result.targetBefore(), result.targetAfter(), request);
            if (result.taxCharged()) {
                events.post(new CoreEvents.TaxCollectedEvent(request.taxCategory(),
                        result.originalAmount(), result.taxAmount(),
                        AccountRef.taxTreasury().key(), result.transactionId()));
                events.post(new CoreEvents.TaxRoutedEvent(request.taxCategory(),
                        result.taxAmount(), result.taxServerBank(), result.taxBurn(),
                        result.transactionId()));
            }
        } else {
            events.post(new CoreEvents.TransactionFailedEvent(request,
                    result.error() == null ? "unknown" : result.error()));
        }
    }

    private void postBalance(AccountRef account, BigDecimal before, BigDecimal after,
                             TransactionRequest request) {
        if (account == null || before == null || after == null || before.compareTo(after) == 0) {
            return;
        }
        events.post(new CoreEvents.BalanceChangedEvent(account.key(), before, after,
                request.reason(), request.transactionId()));
    }

    private static BigDecimal metadataDecimal(Map<String, String> metadata, String key,
                                              BigDecimal fallback) {
        if (metadata == null) {
            return fallback;
        }
        String raw = metadata.get(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static List<String> metadataList(Map<String, String> metadata, String key) {
        if (metadata == null) {
            return List.of();
        }
        String raw = metadata.get(key);
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    private static Map<String, String> withIncomeSource(Map<String, String> metadata,
                                                        String incomeSource) {
        if (incomeSource == null || incomeSource.isBlank()) {
            return metadata == null ? Map.of() : metadata;
        }
        java.util.LinkedHashMap<String, String> copy = new java.util.LinkedHashMap<>(
                metadata == null ? Map.of() : metadata);
        copy.put("income_source", IncomeSource.normalize(incomeSource));
        return copy;
    }

    private static String playerOf(TransactionRequest request) {
        if (request.source() != null && request.source().isPlayerWallet()) {
            return request.source().id();
        }
        if (request.target() != null && request.target().isPlayerWallet()) {
            return request.target().id();
        }
        return null;
    }

    private static String refKey(AccountRef account) {
        return account == null ? null : account.key();
    }

    private static String encodeMetadata(Map<String, String> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        metadata.forEach((key, value) -> parts.add(key + '=' + (value == null ? "" : value)));
        return String.join("\u0001", parts);
    }
}
