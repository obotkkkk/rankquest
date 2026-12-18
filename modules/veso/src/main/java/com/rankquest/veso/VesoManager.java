package com.rankquest.veso;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.NameKey;
import net.minecraft.server.level.ServerPlayer;
import com.rankquest.util.PointAmount;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Dieu phoi module ve so: muc tieu ngay, mua ve, cao o, nhan thuong.
 *
 * <ul>
 *   <li>Moi thay doi Point di qua {@link EconomyManager} voi idempotency key rieng cua ve.</li>
 *   <li>Quy may chu di qua {@link ServerBankManager}: mua ve cong 20 Point, tra thuong tru
 *       dung so Point tra cho nguoi choi.</li>
 *   <li>Khong query DB tren server thread: cac ham {@code *Async} chay tren thread DB cua core
 *       roi quay ve server thread bang callback.</li>
 *   <li>7 vat pham an duoc sinh ngay luc mua va ghi DB, khong bao gio sinh lai khi cao.</li>
 * </ul>
 */
public final class VesoManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    public record PurchaseResult(boolean ok, String error, String ticketId) {
        static PurchaseResult fail(String error) {
            return new PurchaseResult(false, error, null);
        }

        static PurchaseResult ok(String ticketId) {
            return new PurchaseResult(true, null, ticketId);
        }
    }

    public record RevealResult(boolean ok, int mask, String itemId, String error) {
        static RevealResult fail(String error) {
            return new RevealResult(false, 0, null, error);
        }
    }

    public record ClaimResult(boolean ok, int matches, long reward, int mask, String error) {
        static ClaimResult fail(String error) {
            return new ClaimResult(false, 0, 0L, 0, error);
        }
    }

    /** Ghi log canh bao khi quy may chu khong du tra thuong. */
    public record Deficit(String playerName, String ticketId, long payout,
                          BigDecimal bankBefore, BigDecimal deficit) {
    }

    /** Du lieu de mo GUI cao ve: ve, muc tieu ngay va loi (neu co). */
    public record ScratchSnapshot(VesoRepository.Ticket ticket, VesoRepository.Day day, String error) {
    }

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final ServerBankManager bank;
    private final VesoRepository repository;
    private final Random random;
    private volatile VesoConfig config;
    private volatile String cachedDay;
    private volatile String[] cachedTargets;

    public VesoManager(DatabaseManager db, EconomyManager economy, ServerBankManager bank,
                       VesoConfig config, Random random) {
        this.db = db;
        this.economy = economy;
        this.bank = bank;
        this.repository = new VesoRepository(db);
        this.random = random == null ? new Random() : random;
        this.config = config == null ? new VesoConfig() : config;
    }

    public VesoConfig config() {
        return config;
    }

    public void setConfig(VesoConfig newConfig) {
        if (newConfig != null) {
            this.config = newConfig;
        }
    }

    public VesoRepository repository() {
        return repository;
    }

    /** Khoa ngay hien tai theo mui gio module. */
    public String todayKey() {
        return VesoTime.today(config.zone());
    }

    /** Muc tieu dang cache trong bo nho (null neu chua nap). */
    public String[] cachedTargets() {
        return cachedTargets == null ? null : cachedTargets.clone();
    }

    public String cachedDay() {
        return cachedDay;
    }

    public void ensureSchemaSync() {
        repository.ensureSchemaSync();
    }

    // ---------------- muc tieu ngay ----------------

    /**
     * Lay (hoac tao) muc tieu cua hom nay. Callback chay tren server thread.
     *
     * @param created chi true khi vua sinh muc tieu moi cho ngay hien tai
     */
    public void todayAsync(java.util.function.BiConsumer<VesoRepository.Day, Boolean> callback) {
        if (!db.isReady()) {
            onServerThread(() -> callback.accept(null, false));
            return;
        }
        db.async("veso.day", () -> {
            VesoRepository.Day day = null;
            boolean created = false;
            String key = todayKey();
            try {
                repository.ensureSchemaDirect();
                boolean existed = repository.findDayDirect(key) != null;
                day = repository.dayDirect(key, random);
                created = !existed;
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] veso: loi doc muc tieu ngay: {}", e.toString());
            }
            VesoRepository.Day result = day;
            boolean fresh = created;
            onServerThread(() -> {
                if (result != null) {
                    cachedDay = result.day();
                    cachedTargets = result.targets();
                }
                callback.accept(result, fresh);
            });
        });
    }

    // ---------------- doc ve de mo GUI ----------------

    /**
     * Doc ve + muc tieu ngay de mo GUI cao. Callback chay tren server thread.
     * Loi (khong tim thay, khong phai chu ve, ve het han) nam trong {@link ScratchSnapshot#error()}.
     */
    public void loadScratchAsync(String ticketId, String ownerUuid, Consumer<ScratchSnapshot> callback) {
        if (!db.isReady()) {
            callback.accept(new ScratchSnapshot(null, null, "§cHệ thống chưa sẵn sàng."));
            return;
        }
        db.async("veso.scratch", () -> {
            ScratchSnapshot snapshot;
            try {
                repository.ensureSchemaDirect();
                VesoRepository.Ticket ticket = repository.findTicketDirect(ticketId);
                String error = null;
                VesoRepository.Day day = null;
                if (ticket == null) {
                    error = config.messages.not_found;
                } else if (ownerUuid != null && !ownerUuid.equals(ticket.ownerUuid())) {
                    error = config.messages.not_owner;
                } else if (!ticket.day().equals(todayKey())) {
                    error = config.messages.expired;
                } else {
                    day = repository.findDayDirect(ticket.day());
                }
                snapshot = new ScratchSnapshot(ticket, day, error);
            } catch (SQLException | RuntimeException e) {
                LOGGER.error("[RankQuest] veso: loi doc ve {}: {}", ticketId, e.toString());
                snapshot = new ScratchSnapshot(null, null, "§cKhông đọc được vé này.");
            }
            ScratchSnapshot finalSnapshot = snapshot;
            onServerThread(() -> callback.accept(finalSnapshot));
        });
    }

    /**
     * Admin: sinh lai day 7 muc tieu cho ngay hien tai (ghi de muc tieu cu).
     * Callback chay tren server thread.
     */
    public void rerollAsync(Consumer<VesoRepository.Day> callback) {
        if (!db.isReady()) {
            callback.accept(null);
            return;
        }
        db.async("veso.reroll", () -> {
            VesoRepository.Day day = null;
            String key = todayKey();
            try {
                repository.ensureSchemaDirect();
                day = repository.replaceDayDirect(key, VesoItems.roll(random));
            } catch (SQLException | RuntimeException e) {
                LOGGER.error("[RankQuest] veso: loi tao lai muc tieu ngay: {}", e.toString());
            }
            VesoRepository.Day result = day;
            onServerThread(() -> {
                if (result != null) {
                    cachedDay = result.day();
                    cachedTargets = result.targets();
                }
                callback.accept(result);
            });
        });
    }

    // ---------------- mua ve ----------------

    public void purchaseAsync(ServerPlayer player, Consumer<PurchaseResult> callback) {
        if (player == null) {
            callback.accept(PurchaseResult.fail("Chỉ người chơi trong game mới mua được vé."));
            return;
        }
        String ownerName = NameKey.of(player.getScoreboardName());
        String ownerUuid = player.getUUID().toString();
        if (player.getInventory().getFreeSlot() < 0) {
            callback.accept(PurchaseResult.fail(config.messages.inventory_full));
            return;
        }
        if (!db.isReady()) {
            callback.accept(PurchaseResult.fail("§cHệ thống chưa sẵn sàng, thử lại sau."));
            return;
        }
        db.async("veso.purchase", () -> {
            PurchaseResult result = purchaseDirect(ownerName, ownerUuid);
            onServerThread(() -> callback.accept(result));
        });
    }

    /**
     * Mua ve - CHI goi tren thread DB. Tra ve ticket id vua phat hanh.
     *
     * <p>Thu tu: tru Point nguoi mua -> ghi ve (7 item an sinh ngay tai day) -> cong 20 Point
     * vao quy may chu. Ghi ve that bai thi hoan lai Point cho nguoi choi.</p>
     */
    PurchaseResult purchaseDirect(String ownerName, String ownerUuid) {
        final BigDecimal price = config.price();
        String ticketId = "veso-" + UUID.randomUUID();
        String day = todayKey();
        try {
            repository.ensureSchemaDirect();
            repository.dayDirect(day, random);

            if (price.signum() > 0) {
                BigDecimal balance = economy.balanceDecimalSync(ownerName);
                if (balance.compareTo(price) < 0) {
                    return PurchaseResult.fail(config.messages.no_points
                            .replace("{price}", PointAmount.format(price)));
                }
                EconomyManager.DecimalResult paid = economy.subtractDecimalSync(
                        ownerName, price, VesoModule.REASON_BUY,
                        "veso:buy:" + ticketId, ownerName);
                if (!paid.ok()) {
                    return PurchaseResult.fail(paid.error() == null
                            ? "§cKhông trừ được Point, thử lại sau."
                            : "§c" + paid.error());
                }
            }

            VesoRepository.Ticket ticket = new VesoRepository.Ticket(
                    ticketId, ownerUuid, ownerName, day,
                    VesoItems.roll(random), 0, false, System.currentTimeMillis());
            try {
                repository.insertTicketDirect(ticket);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] veso: khong ghi duoc ve {}: {}", ticketId, e.toString());
                refund(ownerName, price, ticketId);
                return PurchaseResult.fail("§cLỗi cơ sở dữ liệu, chưa phát vé (đã hoàn Point).");
            }
            creditBank(price, ticketId, ownerName);
            return PurchaseResult.ok(ticketId);
        } catch (SQLException | RuntimeException e) {
            LOGGER.error("[RankQuest] veso: loi mua ve: {}", e.toString());
            return PurchaseResult.fail("§cKhông mua được vé, thử lại sau.");
        }
    }

    // ---------------- cao ve ----------------

    /**
     * Cao 1 o. Chi doi bitmask, khong bao gio sinh lai item; callback tra ve mask moi
     * va item cua o vua cao.
     */
    public void revealAsync(String ticketId, String ownerUuid, int slot,
                            Consumer<RevealResult> callback) {
        if (!db.isReady()) {
            callback.accept(RevealResult.fail("§cHệ thống chưa sẵn sàng."));
            return;
        }
        db.async("veso.reveal", () -> {
            RevealResult result = revealDirect(ticketId, ownerUuid, slot);
            onServerThread(() -> callback.accept(result));
        });
    }

    /** Cao 1 o - CHI goi tren thread DB. Chi doi bitmask, khong sinh lai item. */
    RevealResult revealDirect(String ticketId, String ownerUuid, int slot) {
        try {
            VesoRepository.Ticket ticket = repository.findTicketDirect(ticketId);
            if (ticket == null) {
                return RevealResult.fail(config.messages.not_found);
            }
            if (ownerUuid != null && !ownerUuid.equals(ticket.ownerUuid())) {
                return RevealResult.fail(config.messages.not_owner);
            }
            if (!ticket.day().equals(todayKey())) {
                return RevealResult.fail(config.messages.expired);
            }
            if (ticket.claimed()) {
                return RevealResult.fail(config.messages.already_claimed);
            }
            if (VesoMath.isRevealed(ticket.revealedMask(), slot)) {
                return RevealResult.fail(config.messages.not_revealed);
            }
            int mask = VesoMath.reveal(ticket.revealedMask(), slot);
            repository.setMaskDirect(ticketId, mask);
            return new RevealResult(true, mask, ticket.items()[slot], null);
        } catch (SQLException | RuntimeException e) {
            LOGGER.error("[RankQuest] veso: loi cao ve {}: {}", ticketId, e.toString());
            return RevealResult.fail("§cKhông cao được ô này, thử lại sau.");
        }
    }

    // ---------------- nhan thuong ----------------

    /**
     * Mo het cac o con lai va tra thuong.
     *
     * <p>Thu tu: danh dau claimed (atomic) -> tra du Point cho nguoi choi -> tru quy may chu.
     * Neu quy khong du, van tra du va ghi log canh bao (quy ve 0).</p>
     */
    public void claimAsync(ServerPlayer player, String ticketId, Consumer<ClaimResult> callback) {
        if (player == null) {
            callback.accept(ClaimResult.fail("Chỉ người chơi trong game mới nhận thưởng."));
            return;
        }
        String ownerUuid = player.getUUID().toString();
        String ownerName = NameKey.of(player.getScoreboardName());
        if (!db.isReady()) {
            callback.accept(ClaimResult.fail("§cHệ thống chưa sẵn sàng."));
            return;
        }
        db.async("veso.claim", () -> {
            Deficit[] deficit = new Deficit[1];
            ClaimResult result = claimDirect(ownerName, ownerUuid, ticketId, deficit);
            onServerThread(() -> {
                if (deficit[0] != null) {
                    VesoModule.warnAdmins(deficit[0]);
                }
                callback.accept(result);
            });
        });
    }

    /**
     * Nhan thuong - CHI goi tren thread DB (xem {@link #claimAsync} cho phan GUI).
     * Neu quy may chu thieu tien, deficit duoc ghi vao {@code deficitOut[0]} de bao admin.
     */
    ClaimResult claimDirect(String ownerName, String ownerUuid, String ticketId,
                            Deficit[] deficitOut) {
        try {
            VesoRepository.Ticket ticket = repository.findTicketDirect(ticketId);
            if (ticket == null) {
                return ClaimResult.fail(config.messages.not_found);
            }
            if (!ownerUuid.equals(ticket.ownerUuid())) {
                return ClaimResult.fail(config.messages.not_owner);
            }
            if (!ticket.day().equals(todayKey())) {
                return ClaimResult.fail(config.messages.expired);
            }
            if (ticket.claimed()) {
                return ClaimResult.fail(config.messages.already_claimed);
            }
            VesoRepository.Day day = repository.findDayDirect(ticket.day());
            String[] targets = day == null ? new String[0] : day.targets();
            int matches = VesoMath.matches(ticket.items(), targets);
            long reward = config.rewardFor(matches);
            int mask = VesoMath.fullMask();

            // Danh dau da nhan thuong TRUOC khi cong Point (chong nhan 2 lan).
            if (!repository.claimDirect(ticketId, mask)) {
                return ClaimResult.fail(config.messages.already_claimed);
            }
            if (reward > 0) {
                payPlayer(ownerName, reward, ticketId);
                Deficit deficit = settleBank(ownerName, ticketId, reward);
                if (deficit != null && deficitOut != null) {
                    deficitOut[0] = deficit;
                }
            }
            return new ClaimResult(true, matches, reward, mask, null);
        } catch (SQLException | RuntimeException e) {
            LOGGER.error("[RankQuest] veso: loi nhan thuong {}: {}", ticketId, e.toString());
            return ClaimResult.fail("§cKhông nhận được thưởng, thử lại sau.");
        }
    }

    private void payPlayer(String ownerName, long reward, String ticketId) {
        BigDecimal amount = BigDecimal.valueOf(reward);
        EconomyManager.DecimalResult paid = economy.addDecimalSync(
                ownerName, amount, VesoModule.REASON_WIN, "veso:claim:" + ticketId, ownerName);
        if (!paid.ok()) {
            LOGGER.error("[RankQuest] veso: khong cong duoc {} Point cho {} (ve {}): {}",
                    reward, ownerName, ticketId, paid.error());
        }
    }

    /**
     * Tru quy may chu dung so Point da tra. Khong du quy -> van tra du cho nguoi choi,
     * quy dua ve 0 va tra ve {@link Deficit} de module ghi log WARN + bao admin.
     */
    private Deficit settleBank(String ownerName, String ticketId, long reward) {
        BigDecimal amount = BigDecimal.valueOf(reward);
        ServerBankManager.DecimalResult result = bank.adjustDecimalSync(
                amount.negate(), VesoModule.REASON_PAYOUT, "veso:bank:" + ticketId, ownerName);
        if (result.ok()) {
            return null;
        }
        BigDecimal before = result.balance() == null ? BigDecimal.ZERO : result.balance();
        BigDecimal deficit = amount.subtract(before.max(BigDecimal.ZERO));
        if (before.signum() > 0) {
            bank.setDecimalSync(BigDecimal.ZERO, VesoModule.REASON_PAYOUT_DEFICIT,
                    "veso:deficit:" + ticketId, ownerName);
        }
        LOGGER.warn("[RankQuest] VESO BANK DEFICIT: player={} ticket={} payout={} bank_before={} "
                        + "deficit={} (da tra du Point cho nguoi choi)",
                ownerName, ticketId, reward, before.toPlainString(), deficit.toPlainString());
        return new Deficit(ownerName, ticketId, reward, before, deficit);
    }

    private void creditBank(BigDecimal price, String ticketId, String ownerName) {
        if (price == null || price.signum() <= 0) {
            return;
        }
        ServerBankManager.DecimalResult result = bank.adjustDecimalSync(
                price, VesoModule.REASON_BUY_BANK, "veso:bank-buy:" + ticketId, ownerName);
        if (!result.ok()) {
            LOGGER.warn("[RankQuest] veso: khong cong duoc {} Point vao quy may chu (ve {}): {}",
                    PointAmount.format(price), ticketId, result.error());
        }
    }

    private void refund(String ownerName, BigDecimal price, String ticketId) {
        if (price == null || price.signum() <= 0) {
            return;
        }
        economy.addDecimalSync(ownerName, price, VesoModule.REASON_REFUND,
                "veso:refund:" + ticketId, ownerName);
    }

    // ---------------- het han 00:00 ----------------

    /**
     * Xoa cac ve het han (khac ngay hien tai) khoi tui nguoi choi.
     * Callback chay tren server thread voi so ve da xoa.
     */
    public void purgeExpiredAsync(ServerPlayer player, Consumer<Integer> callback) {
        if (player == null) {
            callback.accept(0);
            return;
        }
        var inventory = player.getInventory();
        List<String> candidates = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            String id = VesoItemFactory.ticketId(inventory.getItem(slot));
            if (id != null && !candidates.contains(id)) {
                candidates.add(id);
            }
        }
        if (candidates.isEmpty()) {
            callback.accept(0);
            return;
        }
        if (!db.isReady()) {
            callback.accept(0);
            return;
        }
        String today = todayKey();
        db.async("veso.purge", () -> {
            List<String> expired = new ArrayList<>();
            try {
                repository.ensureSchemaDirect();
                for (String id : candidates) {
                    VesoRepository.Ticket ticket = repository.findTicketDirect(id);
                    if (ticket == null || !ticket.day().equals(today)) {
                        expired.add(id);
                    }
                }
            } catch (SQLException | RuntimeException e) {
                LOGGER.error("[RankQuest] veso: loi kiem tra ve het han: {}", e.toString());
            }
            onServerThread(() -> {
                int removed = 0;
                for (String id : expired) {
                    if (VesoItemFactory.removeFromInventory(player, id)) {
                        removed++;
                    }
                }
                callback.accept(removed);
            });
        });
    }

    // ---------------- tien ich ----------------

    private static void onServerThread(Runnable action) {
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(action);
        } else {
            action.run();
        }
    }
}
