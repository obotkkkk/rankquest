package com.rankquest.tax;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionService;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.IncomeTaxRecord;
import com.rankquest.api.tax.TaxBracket;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.api.tax.TaxResult;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Thue thu nhap ca nhan dinh ky tren SO DU: cu {@code interval_days} ngay (mac dinh 3)
 * thu mot lan theo bieu thue luy tien, thu vao luc nguoi choi vao server.
 *
 * <p>Moi lan thu duoc luu vao {@code core_income_tax} de GUI {@code /thue} hien lai
 * (mot o = mot lan thu, lore co ngay thu, so thue va so du con lai).</p>
 *
 * <p>Idempotent theo (nguoi choi, ky) nen restart / vao lai nhieu lan khong thu 2 lan.</p>
 */
public final class IncomeTaxService {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final TaxManager taxes;
    private final EventBus events;
    private final TransactionService transactions;
    private final IncomeTaxRepository repository;
    private final java.util.function.LongSupplier clock;

    public IncomeTaxService(DatabaseManager db, EconomyManager economy, TaxManager taxes,
                            EventBus events, TransactionService transactions) {
        this(db, economy, taxes, events, transactions, System::currentTimeMillis);
    }

    /** Ban co dong ho rieng (dung trong test de mo phong 3 ngay). */
    public IncomeTaxService(DatabaseManager db, EconomyManager economy, TaxManager taxes,
                            EventBus events, TransactionService transactions,
                            java.util.function.LongSupplier clock) {
        this.db = db;
        this.economy = economy;
        this.taxes = taxes;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.repository = new IncomeTaxRepository(db);
    }

    public record Assessment(boolean collected, boolean skipped, String message,
                             IncomeTaxRecord record, String summary) {

        public static Assessment skip(String message) {
            return new Assessment(false, true, message, null, message);
        }
    }

    // ---------------- thoi gian ----------------

    public long periodMillis() {
        return Math.max(1, taxes.incomeTaxIntervalDays()) * 86_400_000L;
    }

    /** Chi so ky hien tai (moi ky = interval_days ngay, moc tu epoch). */
    public long periodIndex(long now) {
        return now / periodMillis();
    }

    public long periodStart(long index) {
        return index * periodMillis();
    }

    public long periodEnd(long index) {
        return periodStart(index) + periodMillis();
    }

    /** Lan thu ke tiep cua nguoi choi (epoch millis), null neu chua co du lieu. */
    public Long nextDueAt(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return null;
        }
        try {
            return db.sync(() -> {
                IncomeTaxRepository.State state = repository.state(db.connection(), key);
                if (state == null) {
                    return null;
                }
                return state.firstSeenAt() + (state.lastPeriod() + 1) * periodMillis();
            });
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc trang thai TNCN cua {}: {}", key, e.toString());
            return null;
        }
    }

    public List<IncomeTaxRecord> history(String playerName, int limit) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return List.of();
        }
        try {
            return db.sync(() -> repository.list(db.connection(), key, limit));
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc lich su TNCN: {}", e.toString());
            return List.of();
        }
    }

    public List<IncomeTaxRecord> historyAll(int limit) {
        try {
            return db.sync(() -> repository.listAll(db.connection(), limit));
        } catch (Exception e) {
            return List.of();
        }
    }

    public BigDecimal totalCollected(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            return db.sync(() -> repository.totalCollected(db.connection(), key));
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    /** Cau hinh hien tai cua TNCN (de hien thi trong GUI / lenh). */
    public Map<String, Object> info() {
        return Map.of(
                "intervalDays", taxes.incomeTaxIntervalDays(),
                "brackets", describeBrackets(),
                "minimum", taxes.policy(TaxCategory.INCOME_TAX).minimumAmount().toPlainString(),
                "enabled", taxes.policy(TaxCategory.INCOME_TAX).enabled());
    }

    // ---------------- thu thue ----------------

    /** Goi khi nguoi choi vao server (server thread). Chay nen va thong bao neu co thu. */
    public void onJoin(ServerPlayer player) {
        if (player == null) {
            return;
        }
        String name = player.getName().getString();
        assessAsync(name, result -> {
            if (result == null || !result.collected()) {
                return;
            }
            var server = com.rankquest.api.RankQuestAPI.server();
            ServerPlayer online = server == null ? null
                    : server.getPlayerList().getPlayerByName(name);
            if (online == null) {
                return;
            }
            online.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "§8[§6thuế TNCN§8] §r" + result.summary()));
        });
    }

    /** Thu thue ngay (dung khi vao server hoac admin ep thu) - callback tren thread goi. */
    public void assessAsync(String playerName, Consumer<Assessment> callback) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            if (callback != null) {
                callback.accept(Assessment.skip("Tên người chơi không hợp lệ"));
            }
            return;
        }
        db.async("tax.income.assess", () -> {
            Assessment result;
            try {
                result = assess(key);
            } catch (Exception e) {
                LOGGER.error("[RankQuest] thu TNCN cho {} loi: {}", key, e.toString());
                result = Assessment.skip("Lỗi khi thu thuế: " + e.getMessage());
            }
            if (callback != null) {
                callback.accept(result);
            }
        });
    }

    /**
     * Thu thue cho mot nguoi choi. CHI goi tren thread DB.
     *
     * <p>Khong boc tat ca trong mot transaction vi TransactionService tu mo transaction
     * rieng; idempotency key theo (nguoi choi, ky) bao dam khong thu hai lan.</p>
     */
    public Assessment assess(String playerName) throws Exception {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return Assessment.skip("Tên người chơi không hợp lệ");
        }
        long now = now();
        IncomeTaxRepository.State state = repository.state(db.connection(), key);
        if (state == null) {
            // Lan dau thay nguoi choi: cho tron mot chu ky roi moi thu.
            repository.saveState(db.connection(), key, now, 0L, null);
            LOGGER.info("[RankQuest] TNCN: bat dau theo doi {}", key);
            return Assessment.skip("Chưa tới kỳ thu thuế");
        }
        long elapsed = now - state.firstSeenAt();
        if (elapsed < periodMillis()) {
            return Assessment.skip("Chưa tới kỳ thu thuế");
        }
        // Ky tinh tu lan dau thay nguoi choi -> doi chu ky cau hinh khong lam thue bi thu 2 lan.
        long index = elapsed / periodMillis();
        if (state.lastPeriod() >= index) {
            return Assessment.skip("Chưa tới kỳ thu thuế");
        }
        BigDecimal balance = economy.balanceDecimalDirect(key);
        if (balance.signum() <= 0) {
            repository.saveState(db.connection(), key, state.firstSeenAt(), index, null);
            return Assessment.skip("Không có Point để thu thuế");
        }
        TaxContext ctx = new TaxContext(TaxCategory.INCOME_TAX, balance, 1,
                AccountRef.playerWallet(key), AccountRef.taxTreasury(),
                TransactionType.CUSTOM, key, Map.of());
        TaxResult tax = taxes.calculate(ctx);
        if (!tax.applied() || tax.taxAmount().signum() <= 0) {
            repository.saveState(db.connection(), key, state.firstSeenAt(), index,
                    System.currentTimeMillis());
            return Assessment.skip("Số dư dưới mức phải chịu thuế TNCN");
        }
        long start = periodStart(index);
        long end = periodEnd(index);
        String idem = "tax.income:" + key + ":" + index;
        TransactionResult result = executeTaxOnly(key, tax, idem, start, end);
        if (!result.ok()) {
            return Assessment.skip(result.error() == null ? "Không thu được thuế" : result.error());
        }
        BigDecimal balanceAfter = result.sourceAfter() == null
                ? balance.subtract(result.taxAmount()) : result.sourceAfter();
        IncomeTaxRecord record = new IncomeTaxRecord(
                "itax-" + index + "-" + key, key, start, end, System.currentTimeMillis(),
                balance, result.taxOriginal(), result.taxReduction(), result.taxAmount(),
                balanceAfter, result.modifierSources(), describeBrackets());
        boolean inserted = repository.insert(db.connection(), record, index,
                result.transactionId());
        repository.saveState(db.connection(), key, state.firstSeenAt(), index,
                System.currentTimeMillis());
        events.post(new CoreEvents.IncomeTaxAssessedEvent(key, record.collectionId(), balance,
                record.originalTax(), record.finalTax(), balanceAfter, start, end));
        String summary = summaryOf(record);
        LOGGER.info("[RankQuest] thu TNCN {}: goc {}, giam {}, thuc thu {}, con lai {}",
                key, record.originalTax().toPlainString(), record.reduction().toPlainString(),
                record.finalTax().toPlainString(), balanceAfter.toPlainString());
        return new Assessment(inserted, false, summary, record, summary);
    }

    private TransactionResult executeTaxOnly(String playerName, TaxResult tax, String idem,
                                             long periodStart, long periodEnd) {
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(playerName))
                .amount(BigDecimal.ZERO)
                .precomputedTax(tax.taxAmount())
                .type(TransactionType.TAX_INCOME)
                .taxCategory(TaxCategory.INCOME_TAX)
                .reason("tax.income")
                .idempotencyKey(idem)
                .actor("system")
                .meta("income_source", IncomeSource.PERIODIC_INCOME_TAX)
                .meta("tax_original", tax.originalTaxAmount().toPlainString())
                .meta("tax_reduction", tax.reductionAmount().toPlainString())
                .meta("tax_modifiers", String.join(",", tax.modifierSources()))
                .meta("period_start", String.valueOf(periodStart))
                .meta("period_end", String.valueOf(periodEnd))
                .build();
        return transactions.execute(request);
    }

    /** Mo ta bieu thue de hien thi (vd "500.000: 0% | 1.000.000: 5%"). */
    public String describeBrackets() {
        StringBuilder out = new StringBuilder();
        for (TaxBracket bracket : taxes.incomeBrackets()) {
            if (out.length() > 0) {
                out.append(" | ");
            }
            out.append("đến ").append(bracket.unbounded() ? "trên"
                    : PointAmount.format(bracket.upTo()));
            out.append(": ").append(bracket.ratePercent().stripTrailingZeros().toPlainString())
                    .append('%');
        }
        return out.toString();
    }

    private long now() {
        return clock.getAsLong();
    }

    private static String summaryOf(IncomeTaxRecord record) {
        StringBuilder out = new StringBuilder();
        out.append("§7Kỳ thuế đã tới hạn. Số dư tính thuế: §e")
                .append(PointAmount.format(record.baseBalance())).append(" Point");
        out.append("§7 · Thuế: §c").append(PointAmount.format(record.finalTax())).append(" Point");
        if (record.reduction().signum() > 0) {
            out.append(" §7(Pet giảm §a").append(PointAmount.format(record.reduction()))
                    .append(" Point§7)");
        }
        out.append("§7 · Còn lại: §e").append(PointAmount.format(record.balanceAfter()))
                .append(" Point");
        out.append("\n§8Mở /thue để xem chi tiết từng lần thu.");
        return out.toString();
    }
}
