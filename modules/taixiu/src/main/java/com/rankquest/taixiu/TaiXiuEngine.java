package com.rankquest.taixiu;

import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class TaiXiuEngine {

    public enum AdvanceStatus {
        MIGRATION_NOT_READY,
        DISABLED,
        OPENED,
        LOCKED,
        RENEWED_EMPTY,
        RESULTED,
        SETTLED,
        VOIDED,
        RECOVERY_BLOCKED,
        WAITING_FOR_PAYOUT,
        WAITING_FOR_SESSION,
        IDLE
    }

    public enum VerifyStatus {
        MATCH,
        MISMATCH,
        NOT_SETTLED,
        ADMIN_OVERRIDE,
        NOT_FOUND
    }

    public record RecoverySummary(int activated, int deleted, List<Long> errorSessions) {
        public RecoverySummary {
            errorSessions = List.copyOf(errorSessions);
        }

        public boolean blocked() {
            return !errorSessions.isEmpty();
        }
    }

    public record AdvanceResult(AdvanceStatus status, Long sessionId, int affected) {
    }

    public record Verification(VerifyStatus status, TaiXiuRepository.SessionRecord session) {
    }

    private record SettlementAttempt(boolean settled,
                                     TaiXiuRepository.SessionRecord nextSession) {
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final int MODULE_SCHEMA_VERSION = 1;
    private static final String STATE_KEY = "state";
    private static final String NEXT_SESSION_OPEN_AT_KEY = "next_session_open_at";

    private final TaiXiuRepository repository;
    private final PointLedger points;
    private final Supplier<TaiXiuConfig> configSupplier;
    private final TaiXiuEventPublisher events;
    private final TaiXiuNotifier notifier;
    private final DisplayBus display;
    private final LongSupplier clock;
    private final SecureRandom secureRandom;
    private final AtomicInteger nextDurationSeconds = new AtomicInteger();
    private final Map<Long, Long> lastEmptyNoticeAt = new HashMap<>();
    private final Set<Long> recoveryAlerts = new HashSet<>();
    private long lastAnnouncedResultSession = -1;
    /** Ket qua da chot luc mo phien: dung lai dung xuc xac nay khi dong phien. */
    private long predeterminedSessionId = -1L;
    private ProvablyFair.Dice predeterminedDice;
    /** Cong tinh thue: null = dung cong legacy theo config (test thuan Java). */
    private TaxPort taxPort;

    public TaiXiuEngine(TaiXiuRepository repository, PointLedger points,
                        Supplier<TaiXiuConfig> configSupplier,
                        TaiXiuEventPublisher events, TaiXiuNotifier notifier,
                        DisplayBus display, LongSupplier clock, SecureRandom secureRandom) {
        this.repository = Objects.requireNonNull(repository);
        this.points = Objects.requireNonNull(points);
        this.configSupplier = Objects.requireNonNull(configSupplier);
        this.events = Objects.requireNonNull(events);
        this.notifier = Objects.requireNonNull(notifier);
        this.display = Objects.requireNonNull(display);
        this.clock = Objects.requireNonNull(clock);
        this.secureRandom = Objects.requireNonNull(secureRandom);
    }

    /** Doi cong tinh thue (Core TaxService khi chay that, config khi test). */
    public void setTaxPort(TaxPort port) {
        this.taxPort = port;
    }

    private TaxPort taxPort() {
        TaxPort port = this.taxPort;
        return port == null ? TaxPort.legacy(currentConfig()) : port;
    }

    public AdvanceResult advance() throws Exception {
        requireDbThread();
        long now = clock.getAsLong();
        try {
            return advanceInternal(now, currentConfig());
        } finally {
            publishDisplay(now);
        }
    }

    private AdvanceResult advanceInternal(long now, TaiXiuConfig config) throws Exception {
        int schemaVersion;
        try {
            schemaVersion = repository.moduleSchemaVersion();
        } catch (SQLException e) {
            return new AdvanceResult(AdvanceStatus.MIGRATION_NOT_READY, null, 0);
        }
        if (schemaVersion < MODULE_SCHEMA_VERSION) {
            return new AdvanceResult(AdvanceStatus.MIGRATION_NOT_READY, null, 0);
        }

        repository.inTransaction(() -> {
            if (repository.setting(STATE_KEY).isEmpty()) {
                repository.setSetting(STATE_KEY, "on");
            }
            repository.initializeBankIfAbsent(config.bank.initial, "system", now);
            return null;
        });

        RecoverySummary recovery = recoverPendingBets();
        if (recovery.blocked()) {
            return new AdvanceResult(AdvanceStatus.RECOVERY_BLOCKED, null, recovery.errorSessions().size());
        }

        Optional<TaiXiuRepository.SessionRecord> current = repository.latestSession();
        if (current.isEmpty()) {
            if (!mayOpenSession(config)) {
                return new AdvanceResult(AdvanceStatus.DISABLED, null, 0);
            }
            TaiXiuRepository.SessionRecord opened = createSession(config, now);
            return new AdvanceResult(AdvanceStatus.OPENED, opened.id(), 1);
        }

        TaiXiuRepository.SessionRecord session = current.get();
        if ("RESULTED".equals(session.state())) {
            return finishResulted(session, config);
        }
        if ("SETTLED".equals(session.state()) || "VOID".equals(session.state())) {
            if (!mayOpenSession(config)) {
                return new AdvanceResult(AdvanceStatus.DISABLED, session.id(), 0);
            }
            return openNextSession(session, config, now);
        }
        if (!"OPEN".equals(session.state()) && !"LOCKED".equals(session.state())) {
            return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
        }

        List<TaiXiuRepository.BetRecord> pending = repository.listBets(session.id(), "PENDING");
        if (!pending.isEmpty()) {
            return new AdvanceResult(AdvanceStatus.RECOVERY_BLOCKED, session.id(), pending.size());
        }
        List<TaiXiuRepository.BetRecord> active = repository.listBets(session.id(), "ACTIVE");
        if (active.isEmpty()) {
            if ("OPEN".equals(session.state()) && now >= session.lockAt()) {
                return renewEmptySession(session, config, now);
            }
            return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
        }

        if ("OPEN".equals(session.state()) && now >= session.lockAt()) {
            long sessionId = session.id();
            boolean locked = repository.inTransaction(() -> repository.lockSession(sessionId));
            if (locked) {
                session = repository.findSession(session.id()).orElseThrow();
                notifier.broadcast(TaiXiuMessages.PREFIX + "§ePhiên #" + session.id()
                        + " đã khóa cược.");
                notifier.playSound(TaiXiuNotifier.Sound.BETTING_LOCKED);
                if (now < session.closesAt()) {
                    return new AdvanceResult(AdvanceStatus.LOCKED, session.id(), 1);
                }
            }
        }
        if (now >= session.closesAt()) {
            return recordRandomResult(session, config, now);
        }
        return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
    }

    public RecoverySummary recoverPendingBets() throws Exception {
        requireDbThread();
        List<TaiXiuRepository.BetRecord> pending = repository.listBetsInStatus("PENDING");
        int activated = 0;
        int deleted = 0;
        Set<Long> errors = new HashSet<>();
        for (TaiXiuRepository.BetRecord bet : pending) {
            String playerKey = NameKey.of(bet.playerName());
            String key = betKey(bet.sessionId(), playerKey);
            TaiXiuRepository.RecoveryLookup lookup = repository.findEconomyTransaction(key);
            if (lookup.status() == TaiXiuRepository.LookupStatus.ERROR) {
                errors.add(bet.sessionId());
                if (recoveryAlerts.add(bet.sessionId())) {
                    LOGGER.error("[RankQuest] Tai Xiu recovery lookup failed; pending bet retained");
                    repository.audit("taixiu", "taixiu.recovery",
                            "session:" + bet.sessionId(), "transaction_lookup_error", "FAILED");
                    notifier.adminAlert(TaiXiuMessages.PREFIX
                            + "§cKhông thể khôi phục cược đang chờ; trò chơi tạm khóa.");
                }
                continue;
            }
            if (lookup.status() == TaiXiuRepository.LookupStatus.NOT_FOUND) {
                boolean removed = repository.inTransaction(
                        () -> repository.deletePendingBet(bet.sessionId(), playerKey));
                if (removed) {
                    deleted++;
                    recoveryAlerts.remove(bet.sessionId());
                }
                continue;
            }

            TaiXiuRepository.EconomyTransaction transaction = lookup.transaction();
            if (!NameKey.same(transaction.playerName(), playerKey)
                    || transaction.amount() != -bet.amount()) {
                errors.add(bet.sessionId());
                if (recoveryAlerts.add(bet.sessionId())) {
                    LOGGER.error("[RankQuest] Tai Xiu recovery transaction mismatch; pending bet retained");
                    repository.audit("taixiu", "taixiu.recovery",
                            "session:" + bet.sessionId(), "transaction_mismatch", "FAILED");
                    notifier.adminAlert(TaiXiuMessages.PREFIX
                            + "§cPhát hiện giao dịch khôi phục không khớp; trò chơi tạm khóa.");
                }
                continue;
            }
            boolean activatedBet = repository.inTransaction(() -> {
                if (!repository.activatePendingBet(bet.sessionId(), playerKey)) {
                    return false;
                }
                repository.adjustBank(bet.amount(), "BET_RECOVERED",
                        "session:" + bet.sessionId(), "taixiu", clock.getAsLong());
                return true;
            });
            if (activatedBet) {
                activated++;
                recoveryAlerts.remove(bet.sessionId());
            }
        }
        return new RecoverySummary(activated, deleted, new ArrayList<>(errors));
    }

    public Verification verify(long sessionId) throws SQLException {
        requireDbThread();
        Optional<TaiXiuRepository.SessionRecord> found = repository.findSession(sessionId);
        if (found.isEmpty()) {
            return new Verification(VerifyStatus.NOT_FOUND, null);
        }
        TaiXiuRepository.SessionRecord session = found.get();
        if (session.adminOverride()) {
            return new Verification(VerifyStatus.ADMIN_OVERRIDE, session);
        }
        if (!"SETTLED".equals(session.state()) || session.seedRevealed() == null) {
            return new Verification(VerifyStatus.NOT_SETTLED, session);
        }
        if (!ProvablyFair.seedHash(session.seedRevealed()).equals(session.seedHash())) {
            return new Verification(VerifyStatus.MISMATCH, session);
        }
        ProvablyFair.Dice dice = ProvablyFair.roll(
                session.id(), session.seedRevealed(), currentConfig().rules.disableSpecial);
        boolean matches = Objects.equals(session.dice1(), dice.first())
                && Objects.equals(session.dice2(), dice.second())
                && Objects.equals(session.dice3(), dice.third())
                && Objects.equals(session.total(), dice.total())
                && Objects.equals(session.result(), dice.outcome().name());
        return new Verification(matches ? VerifyStatus.MATCH : VerifyStatus.MISMATCH, session);
    }

    public AdvanceResult setResult(long sessionId, int first, int second, int third) throws Exception {
        requireDbThread();
        try {
            ProvablyFair.Dice dice = ProvablyFair.fromDice(first, second, third);
            TaiXiuRepository.SessionRecord session = repository.findSession(sessionId).orElse(null);
            if (session == null
                    || !("OPEN".equals(session.state()) || "LOCKED".equals(session.state()))) {
                return new AdvanceResult(AdvanceStatus.IDLE, sessionId, 0);
            }
            boolean recorded = recordResult(session, dice, true, currentConfig(), clock.getAsLong());
            if (!recorded) {
                return new AdvanceResult(AdvanceStatus.IDLE, sessionId, 0);
            }
            return finishResulted(repository.findSession(sessionId).orElseThrow(), currentConfig());
        } finally {
            publishDisplay(clock.getAsLong());
        }
    }

    public AdvanceResult voidCurrent() throws Exception {
        requireDbThread();
        try {
            return voidCurrentInternal();
        } finally {
            publishDisplay(clock.getAsLong());
        }
    }

    private AdvanceResult voidCurrentInternal() throws Exception {
        TaiXiuConfig config = currentConfig();
        RecoverySummary recovery = recoverPendingBets();
        if (recovery.blocked()) {
            return new AdvanceResult(AdvanceStatus.RECOVERY_BLOCKED, null,
                    recovery.errorSessions().size());
        }
        Optional<TaiXiuRepository.SessionRecord> found = repository.latestSession();
        if (found.isEmpty()) {
            return new AdvanceResult(AdvanceStatus.IDLE, null, 0);
        }
        TaiXiuRepository.SessionRecord session = found.get();
        if (!("OPEN".equals(session.state()) || "LOCKED".equals(session.state()))) {
            return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
        }

        for (TaiXiuRepository.BetRecord bet : repository.listBets(session.id(), "ACTIVE")) {
            try {
                if (bet.amount() > Integer.MAX_VALUE) {
                    LOGGER.error("[RankQuest] Tai Xiu refund amount exceeds core API range");
                    continue;
                }
                if (points.addDirect(bet.playerName(), (int) bet.amount(), "taixiu.refund",
                        refundKey(session.id(), bet.playerName()), "taixiu")) {
                    repository.inTransaction(() -> {
                        if (repository.markBetRefunded(session.id(), bet.playerName())) {
                            repository.adjustBank(-bet.amount(), "REFUND",
                                    refundKey(session.id(), bet.playerName()), "taixiu", clock.getAsLong());
                        }
                        return null;
                    });
                }
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] Tai Xiu refund will retry during next advance");
            }
        }

        boolean voided = repository.inTransaction(() -> {
            List<TaiXiuRepository.BetRecord> bets = repository.listBets(session.id(), null);
            if (bets.stream().anyMatch(bet ->
                    "ACTIVE".equals(bet.status()) || "PENDING".equals(bet.status()))) {
                return false;
            }
            if (!repository.voidSession(session.id())) {
                return false;
            }
            long voidedAt = clock.getAsLong();
            repository.setSetting(NEXT_SESSION_OPEN_AT_KEY,
                    Long.toString(nextSessionOpenAt(voidedAt, config)));
            TaiXiuRepository.SessionRecord voidSession =
                    repository.findSession(session.id()).orElseThrow();
            publishEvent("session.voided", voidSession, bets, voidedAt);
            return true;
        });
        if (voided) {
            clearPredetermined(session.id());
            notifier.broadcast(TaiXiuMessages.PREFIX + "§ePhiên #" + session.id()
                    + " đã hủy và hoàn cược.");
            notifier.playSound(TaiXiuNotifier.Sound.SESSION_VOIDED);
            return new AdvanceResult(AdvanceStatus.VOIDED, session.id(), 1);
        }
        return new AdvanceResult(AdvanceStatus.WAITING_FOR_PAYOUT, session.id(), 0);
    }

    public void setGameState(boolean enabled) throws Exception {
        requireDbThread();
        try {
            repository.inTransaction(() -> {
                repository.setSetting(STATE_KEY, enabled ? "on" : "off");
                return null;
            });
        } finally {
            publishDisplay(clock.getAsLong());
        }
    }

    public void setNextDurationSeconds(int seconds) {
        requireDbThread();
        TaiXiuConfig config = currentConfig();
        if (seconds < 10 || seconds > 604_800
                || seconds <= config.session.lockBeforeEndSeconds) {
            throw new IllegalArgumentException("Invalid next session duration");
        }
        nextDurationSeconds.set(seconds);
    }

    public boolean gameEnabled() throws SQLException {
        requireDbThread();
        return gameStateEnabled() && currentConfig().enabled;
    }

    private AdvanceResult renewEmptySession(TaiXiuRepository.SessionRecord session,
                                            TaiXiuConfig config, long now) throws Exception {
        long duration = Math.multiplyExact((long) config.session.durationSeconds, 1_000L);
        // Khi server offline lau, lockAt/closesAt co the da qua rat lau. Phai nhay qua
        // du so chu ky de phien mo lai ngay (lockAt > now), khong cong tung duration
        // mot moi giay lam phien bi khoa hang phut/hang gio.
        long lockWindow = Math.max(0L, Math.subtractExact(session.closesAt(), session.lockAt()));
        long steps = Math.max(1L, Math.floorDiv(now - session.lockAt(), duration) + 1L);
        long nextLockAt;
        long nextClosesAt;
        try {
            long shift = Math.multiplyExact(steps, duration);
            nextLockAt = Math.addExact(session.lockAt(), shift);
            nextClosesAt = Math.addExact(session.closesAt(), shift);
        } catch (ArithmeticException overflow) {
            nextClosesAt = Math.addExact(now, duration);
            nextLockAt = Math.subtractExact(nextClosesAt, lockWindow);
        }
        final long finalLockAt = nextLockAt;
        final long finalClosesAt = nextClosesAt;
        boolean renewed = repository.inTransaction(
                () -> repository.renewOpenSession(session.id(), finalClosesAt, finalLockAt));
        if (!renewed) {
            return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
        }
        TaiXiuRepository.SessionRecord renewedSession = repository.findSession(session.id()).orElseThrow();
        display.publishSession(renewedSession, List.of(), true, true, now);
        long noticeInterval = Math.multiplyExact((long) config.session.emptyNoticeMinutes, 60_000L);
        long lastNotice = lastEmptyNoticeAt.getOrDefault(session.id(), Long.MIN_VALUE);
        if (lastNotice == Long.MIN_VALUE || now - lastNotice >= noticeInterval) {
            notifier.broadcast(TaiXiuMessages.PREFIX + "§ePhiên #" + session.id()
                    + " chưa có ai cược, tiếp tục nhận cược.");
            lastEmptyNoticeAt.put(session.id(), now);
        }
        return new AdvanceResult(AdvanceStatus.RENEWED_EMPTY, session.id(), 1);
    }

    private AdvanceResult recordRandomResult(TaiXiuRepository.SessionRecord session,
                                             TaiXiuConfig config, long now) throws Exception {
        ProvablyFair.Dice dice = predeterminedSessionId == session.id()
                && predeterminedDice != null
                ? predeterminedDice
                : ProvablyFair.roll(session.id(), session.seed(), config.rules.disableSpecial);
        if (!recordResult(session, dice, false, config, now)) {
            return new AdvanceResult(AdvanceStatus.IDLE, session.id(), 0);
        }
        return finishResulted(repository.findSession(session.id()).orElseThrow(), config);
    }

    private boolean recordResult(TaiXiuRepository.SessionRecord session, ProvablyFair.Dice dice,
                                 boolean adminOverride, TaiXiuConfig config, long now) throws Exception {
        return repository.inTransaction(() -> {
            List<TaiXiuRepository.BetRecord> active = repository.listBets(session.id(), "ACTIVE");
            if (!repository.recordSessionResult(session.id(), dice, adminOverride, now)) {
                return false;
            }
            for (TaiXiuRepository.BetRecord bet : active) {
                boolean won = dice.outcome() != ProvablyFair.Outcome.SPECIAL
                        && bet.side().equals(dice.outcome().name());
                long gross = Math.multiplyExact(bet.amount(), 2L);
                long tax = won ? Math.max(0L, taxPort().taxOnWin(bet.amount(), gross,
                        bet.playerName())) : 0L;
                if (tax > gross) {
                    tax = gross;
                }
                long payout = won ? gross - tax : 0L;
                if (!repository.resolveActiveBet(session.id(), bet.playerName(), won, payout, tax)) {
                    throw new SQLException("Could not resolve active bet");
                }
            }
            return true;
        });
    }

    private AdvanceResult finishResulted(TaiXiuRepository.SessionRecord session,
                                         TaiXiuConfig config) throws Exception {
        announceResult(session);
        for (TaiXiuRepository.BetRecord bet : repository.listBets(session.id(), "WON")) {
            try {
                if (bet.payout() > Integer.MAX_VALUE) {
                    LOGGER.error("[RankQuest] Tai Xiu payout exceeds core API range; bet retained");
                    notifier.adminAlert(TaiXiuMessages.PREFIX
                            + "§cKhoản trả thưởng vượt giới hạn Point; sẽ thử lại.");
                    continue;
                }
                boolean credited = points.addDirect(bet.playerName(), (int) bet.payout(),
                        "taixiu.payout", payoutKey(session.id(), bet.playerName()), "taixiu");
                if (!credited) {
                    continue;
                }
                repository.inTransaction(() -> {
                    if (repository.markBetPaid(session.id(), bet.playerName())) {
                        repository.adjustBank(-bet.payout(), "PAYOUT",
                                payoutKey(session.id(), bet.playerName()), "taixiu", clock.getAsLong());
                    }
                    return null;
                });
                // Ghi nhan thue vao so cai Core (neu co) - chi tren phan loi nhuan rong.
                try {
                    taxPort().collect(session.id(), bet.playerName(), bet.amount(),
                            Math.multiplyExact(bet.amount(), 2L), bet.tax());
                } catch (RuntimeException e) {
                    LOGGER.warn("[RankQuest] Tai Xiu khong ghi duoc thue vao so cai: {}",
                            e.toString());
                }
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] Tai Xiu payout will retry during next advance");
            }
        }

        int durationOverride = nextDurationSeconds.get();
        SettlementAttempt settlement = repository.inTransaction(() -> {
            List<TaiXiuRepository.BetRecord> bets = repository.listBets(session.id(), null);
            if (bets.stream().anyMatch(bet ->
                    "ACTIVE".equals(bet.status()) || "PENDING".equals(bet.status())
                            || "WON".equals(bet.status()))) {
                return new SettlementAttempt(false, null);
            }
            long settledAt = clock.getAsLong();
            if (!repository.settleSession(session.id(), settledAt)) {
                return new SettlementAttempt(false, null);
            }
            TaiXiuRepository.SessionRecord settledSession =
                    repository.findSession(session.id()).orElseThrow();
            List<TaiXiuRepository.BetRecord> settledBets =
                    repository.listBets(session.id(), null);
            publishEvent("session.settled", settledSession, settledBets, settledAt);
            repository.setSetting(NEXT_SESSION_OPEN_AT_KEY,
                    Long.toString(nextSessionOpenAt(settledAt, config)));
            TaiXiuRepository.SessionRecord nextSession = null;
            if (config.session.nextSessionDelaySeconds == 0 && mayOpenSession(config)) {
                repository.deleteSetting(NEXT_SESSION_OPEN_AT_KEY);
                nextSession = createSessionInTransaction(config, settledAt);
            }
            return new SettlementAttempt(true, nextSession);
        });
        if (!settlement.settled()) {
            return new AdvanceResult(AdvanceStatus.WAITING_FOR_PAYOUT, session.id(), 0);
        }
        clearPredetermined(session.id());
        if (settlement.nextSession() != null && durationOverride != 0) {
            nextDurationSeconds.compareAndSet(durationOverride, 0);
        }
        if (config.fairness.exposeSeed) {
            notifier.broadcast(TaiXiuMessages.PREFIX + "§aPhiên #" + session.id()
                    + " đã tất toán. Dùng /taixiu verify " + session.id()
                    + " để xem seed và xác minh kết quả.");
        } else {
            notifier.broadcast(TaiXiuMessages.PREFIX + "§aPhiên #" + session.id()
                    + " đã tất toán.");
        }
        display.clear(clock.getAsLong());
        if (settlement.nextSession() != null) {
            announceOpened(settlement.nextSession());
        }
        return new AdvanceResult(AdvanceStatus.SETTLED, session.id(), 1);
    }

    private TaiXiuRepository.SessionRecord createSession(TaiXiuConfig config, long now)
            throws Exception {
        int durationOverride = nextDurationSeconds.get();
        TaiXiuRepository.SessionRecord created = repository.inTransaction(
                () -> createSessionInTransaction(config, now));
        if (durationOverride != 0) {
            nextDurationSeconds.compareAndSet(durationOverride, 0);
        }
        announceOpened(created);
        return created;
    }

    private void announceOpened(TaiXiuRepository.SessionRecord created) {
        String message = TaiXiuMessages.PREFIX + "§aMở phiên #" + created.id();
        if (currentConfig().fairness.exposeSeed) {
            message = message + " §7seed_hash: §f" + created.seedHash();
        }
        notifier.broadcast(message);
        notifier.playSound(TaiXiuNotifier.Sound.SESSION_OPENED);
        display.publishSession(created, List.of(), true, false, clock.getAsLong());
    }

    private AdvanceResult openNextSession(TaiXiuRepository.SessionRecord previous,
                                          TaiXiuConfig config, long now) throws Exception {
        int durationOverride = nextDurationSeconds.get();
        TaiXiuRepository.SessionRecord opened = repository.inTransaction(() -> {
            long openAt = scheduledNextSessionAt(previous, config);
            if (now < openAt) {
                return null;
            }
            repository.deleteSetting(NEXT_SESSION_OPEN_AT_KEY);
            return createSessionInTransaction(config, now);
        });
        if (opened == null) {
            return new AdvanceResult(AdvanceStatus.WAITING_FOR_SESSION, previous.id(), 0);
        }
        if (durationOverride != 0) {
            nextDurationSeconds.compareAndSet(durationOverride, 0);
        }
        announceOpened(opened);
        return new AdvanceResult(AdvanceStatus.OPENED, opened.id(), 1);
    }

    private long scheduledNextSessionAt(TaiXiuRepository.SessionRecord previous,
                                       TaiXiuConfig config) throws SQLException {
        Optional<String> configured = repository.setting(NEXT_SESSION_OPEN_AT_KEY);
        if (configured.isPresent()) {
            try {
                return Long.parseLong(configured.get());
            } catch (NumberFormatException e) {
                throw new SQLException("Invalid scheduled Tai Xiu session time", e);
            }
        }
        if ("SETTLED".equals(previous.state()) && previous.settledAt() != null) {
            return nextSessionOpenAt(previous.settledAt(), config);
        }
        return clock.getAsLong();
    }

    private static long nextSessionOpenAt(long closedAt, TaiXiuConfig config) {
        return Math.addExact(closedAt,
                Math.multiplyExact((long) config.session.nextSessionDelaySeconds, 1_000L));
    }

    /** Cong bo anh chup hien thi sau khi trang thai da commit; loi hien thi khong chan luong tien. */
    private void publishDisplay(long now) {
        try {
            Optional<TaiXiuRepository.SessionRecord> latest = repository.latestSession();
            if (latest.isEmpty()
                    || DisplayBus.stateOf(latest.get().state()) == DisplayState.State.NONE) {
                display.clear(now);
                return;
            }
            TaiXiuRepository.SessionRecord session = latest.get();
            List<TaiXiuRepository.BetRecord> active = repository.listBets(session.id(), "ACTIVE");
            DisplayState previous = display.current();
            boolean renewedEmpty = previous != null
                    && previous.sessionId() == session.id()
                    && previous.closesAtMs() == session.closesAt()
                    && previous.renewedEmpty();
            boolean accepting = gameStateEnabled() && currentConfig().enabled;
            display.publishSession(session, active, accepting, renewedEmpty, now);
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] Tai Xiu display snapshot failed; keeping previous display");
        }
    }

    private TaiXiuRepository.SessionRecord createSessionInTransaction(TaiXiuConfig config, long now)
            throws SQLException {
        int durationSeconds = nextDurationSeconds.get();
        if (durationSeconds == 0) {
            durationSeconds = config.session.durationSeconds;
        }
        if (durationSeconds < 10 || durationSeconds > 604_800
                || durationSeconds <= config.session.lockBeforeEndSeconds) {
            throw new IllegalArgumentException("Invalid configured session duration");
        }
        long closesAt = Math.addExact(now, Math.multiplyExact((long) durationSeconds, 1_000L));
        long lockAt = closesAt
                - Math.multiplyExact((long) config.session.lockBeforeEndSeconds, 1_000L);
        String seed = ProvablyFair.newSeedHex(secureRandom);
        long id = repository.insertSession(new TaiXiuRepository.SessionDraft(
                "OPEN", seed, ProvablyFair.seedHash(seed), now, closesAt, lockAt));
        TaiXiuRepository.SessionRecord session = repository.findSession(id).orElseThrow();
        publishEvent("session.opened", session, List.of(), now);
        ProvablyFair.Dice predetermined = ProvablyFair.roll(id, seed,
                config.rules.disableSpecial);
        predeterminedSessionId = id;
        predeterminedDice = predetermined;
        publishPredetermined(session, predetermined, now);
        return session;
    }

    /** Chot ket qua ngay khi mo phien va day webhook neu event duoc bat. */
    private void publishPredetermined(TaiXiuRepository.SessionRecord session,
                                      ProvablyFair.Dice dice, long now) throws SQLException {
        if (!events.enabledFor("session.predetermined")) {
            return;
        }
        String eventId = UUID.randomUUID().toString();
        String payload = events.predeterminedPayload(eventId, session, dice, now);
        repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                eventId, "session.predetermined", session.id(), payload, now, now));
    }

    private void clearPredetermined(long sessionId) {
        if (predeterminedSessionId == sessionId) {
            predeterminedSessionId = -1L;
            predeterminedDice = null;
        }
    }

    private void publishEvent(String event, TaiXiuRepository.SessionRecord session,
                              List<TaiXiuRepository.BetRecord> bets, long now) throws SQLException {
        if (!events.enabledFor(event)) {
            return;
        }
        String eventId = UUID.randomUUID().toString();
        String payload = events.payload(event, eventId, session, bets, now);
        repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                eventId, event, session.id(), payload, now, now));
    }

    private void announceResult(TaiXiuRepository.SessionRecord session) throws SQLException {
        if (lastAnnouncedResultSession == session.id()) {
            return;
        }
        lastAnnouncedResultSession = session.id();
        notifier.broadcast(TaiXiuMessages.PREFIX + "§ePhiên #" + session.id()
                + " kết quả: §f" + session.dice1() + " - " + session.dice2() + " - "
                + session.dice3() + " §7(tổng " + session.total() + ") §a"
                + outcomeText(session.result()) + ".");
        notifier.playSound(TaiXiuNotifier.Sound.RESULT);
        String winners = repository.listBets(session.id(), "WON").stream()
                .sorted(java.util.Comparator.comparingLong(TaiXiuRepository.BetRecord::payout)
                        .reversed().thenComparing(TaiXiuRepository.BetRecord::playerName,
                                String.CASE_INSENSITIVE_ORDER))
                .limit(3)
                .map(bet -> bet.playerName() + " (" + bet.payout() + " Point)")
                .reduce((first, second) -> first + ", " + second)
                .orElse("không có người thắng");
        notifier.broadcast(TaiXiuMessages.PREFIX + "§7Top thắng: §f" + winners);
    }

    private boolean gameStateEnabled() throws SQLException {
        return "on".equalsIgnoreCase(repository.setting(STATE_KEY).orElse("on"));
    }

    private boolean mayOpenSession(TaiXiuConfig config) throws SQLException {
        return config.enabled && config.session.autoStart && gameStateEnabled();
    }

    private TaiXiuConfig currentConfig() {
        TaiXiuConfig config = Objects.requireNonNull(configSupplier.get());
        config.validate();
        return config;
    }

    static long tax(long stake, TaiXiuConfig config, String playerName) {
        if (config.rules.taxBypass.contains(NameKey.of(playerName))) {
            return 0L;
        }
        return Math.addExact(Math.multiplyExact(stake, config.rules.taxPercent), 50L) / 100L;
    }

    static long payout(long stake, TaiXiuConfig config, String playerName) {
        return Math.subtractExact(Math.multiplyExact(stake, 2L), tax(stake, config, playerName));
    }

    private static String outcomeText(String outcome) {
        return switch (outcome) {
            case "TAI" -> "TÀI";
            case "XIU" -> "XỈU";
            case "SPECIAL" -> "SPECIAL";
            default -> outcome;
        };
    }

    private static String betKey(long sessionId, String nameKey) {
        return "taixiu:bet:" + sessionId + ":" + nameKey;
    }

    private static String payoutKey(long sessionId, String playerName) {
        return "taixiu:payout:" + sessionId + ":" + NameKey.of(playerName);
    }

    private static String refundKey(long sessionId, String playerName) {
        return "taixiu:refund:" + sessionId + ":" + NameKey.of(playerName);
    }

    private void requireDbThread() {
        if (!repository.isDbThread()) {
            throw new IllegalStateException("Tai Xiu engine must run on the DB thread");
        }
    }
}
