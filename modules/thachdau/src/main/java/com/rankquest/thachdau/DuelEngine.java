package com.rankquest.thachdau;

import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * May trang thai thach dau (thuan Java, chay tren thread DB cua core).
 * Quyet dinh thang/thua/hoa, quan ly loi moi RAM, hang doi su kien theo tick.
 * Moi thao tac Minecraft di qua {@link DuelNotifier} (adapter tu chuyen server thread).
 */
public final class DuelEngine {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final String ACTOR = "thachdau";

    /** Snapshot mot tran dang ACTIVE cho thanh dem nguoc. */
    public record ActiveView(long id, String challenger, String challenged, long amount,
                             long startsAt, long endsAt) {
    }

    /** Ket qua mot thao tac: ok + ma ly do (cho test/log) + id tran neu co. */
    public record Result(boolean ok, String code, long duelId) {
        static Result ok(long duelId) {
            return new Result(true, "ok", duelId);
        }

        static Result fail(String code) {
            return new Result(false, code, 0L);
        }
    }

    private final DuelRepository repository;
    private final PointGateway points;
    private final BalanceLookup balances;
    private final Supplier<ThachDauConfig> config;
    private final DuelNotifier notifier;
    private final AuditSink audit;
    private final LongSupplier clock;

    /** Loi moi dang cho, khoa = ten nguoi duoc thach (NameKey). */
    private final Map<String, DuelInvite> invites = new HashMap<>();
    /** Cooldown gui loi moi, khoa = ten nguoi thach (NameKey). */
    private final Map<String, Long> cooldowns = new HashMap<>();
    /** Su kien cho xu ly cuoi tick. */
    private final Queue<DuelEvent> events = new ConcurrentLinkedQueue<>();
    /** Su kien den khi tran con STAKING, ap dung ngay sau khi ACTIVE. */
    private final Map<Long, List<DuelEvent>> stakingEvents = new HashMap<>();
    /** Yeu cau admin huy tran dang STAKING. */
    private final Map<Long, String> pendingCancels = new HashMap<>();
    /** Ten hien thi (giu nguyen hoa/thuong) theo id tran; DB chi luu ten chuan hoa. */
    private final Map<Long, String[]> displayNames = new HashMap<>();
    /** Da bao admin ve tran chua tra duoc thuong (tranh spam log). */
    private final Set<Long> unpaidAlerted = new HashSet<>();
    /** Con buoc tra tien do -> moi tick thu lai; sach thi tat de khong quet DB moi tick. */
    private boolean retryPending;

    private volatile List<ActiveView> activeViews = List.of();
    /** Ban sao loi moi cho server thread doc (chi doc). */
    private volatile List<DuelInvite> inviteSnapshot = List.of();
    private boolean open;
    private boolean closing;

    public DuelEngine(DuelRepository repository, PointGateway points, BalanceLookup balances,
                      Supplier<ThachDauConfig> config, DuelNotifier notifier, AuditSink audit,
                      LongSupplier clock) {
        this.repository = repository;
        this.points = points;
        this.balances = balances;
        this.config = config;
        this.notifier = notifier;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------- vong doi module ----------------

    /** Kiem tra schema, chay khoi phuc, chi mo nhan loi moi khi moi thu sach. */
    public void startup() {
        closing = false;
        open = false;
        if (!repository.schemaReady()) {
            failStartup("migration chua chay xong");
            return;
        }
        boolean stateOn;
        DuelRecovery.Report report;
        try {
            stateOn = repository.inTransaction(repository::moduleStateOn);
            report = repository.inTransaction(
                    () -> new DuelRecovery(repository, points, clock.getAsLong()).run());
        } catch (Exception e) {
            failStartup("loi khoi phuc: " + e.getMessage());
            return;
        }
        for (String message : report.messages()) {
            LOGGER.info("[RankQuest] thachdau khoi phuc: {}", message);
        }
        refreshViews();
        if (!report.clean()) {
            failStartup("khoi phuc con " + report.errors() + " loi");
            return;
        }
        if (!stateOn) {
            open = false;
            LOGGER.warn("[RankQuest] thachdau: admin da tat module, khong mo nhan loi moi");
            return;
        }
        open = true;
        retryPending = true;
        refreshInviteSnapshot();
        audit.record(ACTOR, "thachdau_startup", "-",
                "checked=" + report.checked() + " refunded=" + report.refundedSides()
                        + " drawn=" + report.drawn() + " prizes=" + report.prizesPaid(), "OK");
        LOGGER.info("[RankQuest] thachdau: mo nhan loi moi (khoi phuc {} tran, hoan {} ben, thuong {})",
                report.checked(), report.refundedSides(), report.prizesPaid());
    }

    private void failStartup(String reason) {
        open = false;
        LOGGER.error("[RankQuest] thachdau: module o trang thai DONG ({})", reason);
        audit.record(ACTOR, "thachdau_startup", "-", reason, "DENIED");
        notifier.adminAlert("§c[Thách đấu] module đang ĐÓNG: " + reason);
    }

    /** Server dang tat: khong tinh thua, don trang thai RAM. */
    public void shutdownNow() {
        closing = true;
        events.clear();
        stakingEvents.clear();
        invites.clear();
        cooldowns.clear();
        pendingCancels.clear();
        displayNames.clear();
        activeViews = List.of();
        inviteSnapshot = List.of();
        notifier.stopAllBossbars();
    }

    /** Module dang nhan loi moi (da khoi phuc xong va config bat). */
    public boolean isOpen() {
        return open;
    }

    /** Nhan loi moi duoc hay khong (open + config.enabled). */
    public boolean accepting() {
        return open && config.get().enabled;
    }

    public boolean moduleStateOn() {
        try {
            return repository.inTransaction(repository::moduleStateOn);
        } catch (Exception e) {
            return false;
        }
    }

    public Result setOpen(boolean on, String actor) {
        try {
            repository.inTransaction(() -> {
                repository.setModuleState(on, clock.getAsLong());
                return null;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong doi duoc trang thai ({})", e.toString());
            return Result.fail("error");
        }
        open = on;
        if (!on) {
            invites.clear();
        }
        refreshInviteSnapshot();
        audit.record(actor, "thachdau_state", "-", on ? "ON" : "OFF", "OK");
        return Result.ok(0L);
    }

    public List<ActiveView> activeViews() {
        return activeViews;
    }

    // ---------------- tick ----------------

    public void tick() {
        long now = clock.getAsLong();
        expireInvites(now);
        expireCooldowns(now);
        promoteStakingEvents();
        processEvents(now);
        processTimeouts(now);
        retryPendingMoney(now);
        refreshViews();
    }

    public void push(DuelEvent event) {
        if (event == null) {
            return;
        }
        if (closing && event instanceof DuelEvent.Quit) {
            return;
        }
        if (event instanceof DuelEvent.Shutdown) {
            return;
        }
        events.add(event);
    }

    /** Su kien cho tu luc STAKING: khi tran da ACTIVE thi day sang hang doi chinh. */
    private void promoteStakingEvents() {
        if (stakingEvents.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Long, List<DuelEvent>>> iterator = stakingEvents.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, List<DuelEvent>> entry = iterator.next();
            DuelRow row = findDuel(entry.getKey());
            if (row == null || row.state() != DuelState.STAKING) {
                events.addAll(entry.getValue());
                iterator.remove();
            }
        }
    }

    private void processEvents(long now) {
        List<DuelEvent> batch = new ArrayList<>();
        while (!events.isEmpty()) {
            batch.add(events.poll());
        }
        if (batch.isEmpty()) {
            return;
        }
        Map<Long, List<DuelEvent>> perDuel = new LinkedHashMap<>();
        for (DuelEvent event : batch) {
            DuelRow row = openDuelRow(event.player());
            if (row == null) {
                continue;
            }
            if (row.state() == DuelState.STAKING) {
                stakingEvents.computeIfAbsent(row.id(), key -> new ArrayList<>()).add(event);
                continue;
            }
            if (row.state() == DuelState.ACTIVE) {
                List<DuelEvent> list = perDuel.computeIfAbsent(row.id(), key -> {
                    List<DuelEvent> fresh = new ArrayList<>();
                    List<DuelEvent> queued = stakingEvents.remove(row.id());
                    if (queued != null) {
                        fresh.addAll(queued);
                    }
                    return fresh;
                });
                list.add(event);
            }
        }
        for (Map.Entry<Long, List<DuelEvent>> entry : perDuel.entrySet()) {
            resolveBatch(entry.getKey(), entry.getValue(), now);
        }
    }

    private void resolveBatch(long duelId, List<DuelEvent> batch, long now) {
        DuelRow row = findDuel(duelId);
        if (row == null || row.state() != DuelState.ACTIVE) {
            return;
        }
        boolean loseA = false;
        boolean loseB = false;
        DuelReason reasonA = null;
        DuelReason reasonB = null;

        for (DuelEvent event : batch) {
            if (event instanceof DuelEvent.GamemodeChange) {
                draw(row, DuelReason.GAMEMODE, now);
                return;
            }
            String name = event.player();
            boolean isA = NameKey.same(name, row.challenger());
            String opponent = isA ? row.challenged() : row.challenger();
            DuelReason reason = null;
            switch (event) {
                case DuelEvent.Death death -> reason = death.killer() != null
                        && NameKey.same(death.killer(), opponent)
                        ? DuelReason.KILLED_BY_OPPONENT : DuelReason.DEATH;
                case DuelEvent.Quit quit -> reason = DuelReason.QUIT;
                case DuelEvent.TotemPop totem ->
                        reason = config.get().duel.loseOnTotemPop ? DuelReason.TOTEM : null;
                default -> reason = null;
            }
            if (reason == null) {
                continue;
            }
            if (isA) {
                loseA = true;
                reasonA = reason;
            } else {
                loseB = true;
                reasonB = reason;
            }
        }

        if (loseA && loseB) {
            draw(row, DuelReason.BOTH_DOWN, now);
            return;
        }
        if (!loseA && !loseB) {
            return;
        }
        String winner = loseA ? row.challenged() : row.challenger();
        String loser = loseA ? row.challenger() : row.challenged();
        finish(row, winner, loser, loseA ? reasonA : reasonB, now);
    }

    private void processTimeouts(long now) {
        List<DuelRow> active;
        try {
            active = repository.inTransaction(repository::activeDuels);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong doc duoc tran ACTIVE ({})", e.toString());
            return;
        }
        for (DuelRow row : active) {
            if (row.endsAt() != null && row.endsAt() <= now) {
                draw(row, DuelReason.TIMEOUT, now);
            }
        }
    }

    /** Thu lai cac buoc tra tien con do (loi tam thoi, crash...). */
    private void retryPendingMoney(long now) {
        if (!retryPending) {
            return;
        }
        List<DuelRow> unpaid;
        List<DuelRow> refundPending;
        try {
            unpaid = repository.inTransaction(repository::finishedWithoutPrize);
            refundPending = repository.inTransaction(repository::refundsPending);
        } catch (Exception e) {
            return;
        }
        if (unpaid.isEmpty() && refundPending.isEmpty()) {
            retryPending = false;
            return;
        }
        for (DuelRow row : unpaid) {
            DuelMoney.Outcome outcome = DuelMoney.applyOnce(repository, points, row.winner(),
                    row.prize(), DuelKeys.REASON_PRIZE, DuelKeys.prize(row.id(), row.winner()),
                    ACTOR);
            if (outcome == DuelMoney.Outcome.ERROR) {
                alertUnpaid(row);
                continue;
            }
            try {
                repository.inTransaction(() -> repository.markPrizePaid(row.id(), row.prize()));
                audit.record(ACTOR, "thachdau_prize_retry", row.winner(),
                        "duel=" + row.id() + " prize=" + row.prize(), "OK");
            } catch (Exception e) {
                LOGGER.error("[RankQuest] thachdau: khong ghi duoc prize_paid ({})", e.toString());
            }
        }
        for (DuelRow row : refundPending) {
            if (!refundAll(row)) {
                notifier.adminAlert("§c[Thách đấu] trận #" + row.id()
                        + " chưa hoàn được tiền, sẽ thử lại");
                continue;
            }
            audit.record(ACTOR, "thachdau_refund_retry", "-", "duel=" + row.id(), "OK");
        }
    }

    private void alertUnpaid(DuelRow row) {
        retryPending = true;
        if (!unpaidAlerted.add(row.id())) {
            return;
        }
        audit.record(ACTOR, "thachdau_prize_failed", row.winner(),
                "duel=" + row.id() + " prize=" + row.prize(), "ERROR");
        notifier.adminAlert("§c[Thách đấu] trận #" + row.id()
                + " chưa trả được thưởng, sẽ thử lại ở tick sau");
    }

    // ---------------- lenh cua nguoi choi ----------------

    public Result request(PlayerSnapshot challenger, PlayerSnapshot target, long amount) {
        long now = clock.getAsLong();
        ThachDauConfig cfg = config.get();
        ThachDauConfig.Messages messages = cfg.messages;
        String code = validateRequest(challenger, target, amount, now, cfg);
        if (code != null) {
            notifier.chat(challenger.name(), requestErrorText(code, challenger, target, amount, cfg, now));
            return Result.fail(code);
        }

        String challengerKey = NameKey.of(challenger.name());
        String targetKey = NameKey.of(target.name());
        long expiresAt = now + cfg.request.timeoutSeconds * 1000L;
        DuelInvite invite = new DuelInvite(challenger.name(), target.name(), challengerKey,
                targetKey, amount, now, expiresAt);
        invites.put(targetKey, invite);
        cooldowns.put(challengerKey, now + cfg.request.cooldownSeconds * 1000L);

        notifier.chat(challenger.name(), DuelMessages.render(messages.requestSent,
                vars("opponent", target.name(), "amount", Long.toString(amount))));
        int balance = balances.balance(target.name());
        notifier.invite(invite, challenger.name(), target.name(), balance >= amount, balance);
        notifier.sound(target.name(), SoundSlot.REQUEST);
        refreshInviteSnapshot();
        audit.record(challenger.name(), "thachdau_request", target.name(),
                "amount=" + amount, "OK");
        return Result.ok(0L);
    }

    /** Tra ve ma loi, hoac null khi moi thu hop le. */
    private String validateRequest(PlayerSnapshot challenger, PlayerSnapshot target, long amount,
                                   long now, ThachDauConfig cfg) {
        if (!open) {
            return "closed";
        }
        if (!cfg.enabled) {
            return "disabled";
        }
        if (!challenger.allowedToParticipate() || !target.allowedToParticipate()) {
            return "participate";
        }
        if (challenger.bot() || target.bot()) {
            return "bot";
        }
        if (NameKey.same(challenger.name(), target.name())) {
            return "self";
        }
        if (!challenger.online() || !target.online()) {
            return "offline";
        }
        if (!challenger.canFight() || !target.canFight()) {
            return "gamemode";
        }
        if (!challenger.pvpAllowed() || !target.pvpAllowed()) {
            return "pvp";
        }
        if (amount < cfg.duel.minAmount || amount > cfg.duel.maxAmount) {
            return "amount";
        }
        if (!DuelMath.fitsInt(DuelMath.pool(amount))) {
            return "amount";
        }
        if (balances.balance(challenger.name()) < amount) {
            return "insufficient";
        }
        if (openDuelRow(challenger.name()) != null) {
            return "busy_self";
        }
        if (openDuelRow(target.name()) != null) {
            return "busy_target";
        }
        String challengerKey = NameKey.of(challenger.name());
        if (invites.containsKey(challengerKey) || hasOutgoingInvite(challengerKey)) {
            return "pending_self";
        }
        if (invites.containsKey(NameKey.of(target.name()))) {
            return "pending_target";
        }
        Long until = cooldowns.get(challengerKey);
        if (until != null && until > now) {
            return "cooldown";
        }
        return null;
    }

    private String requestErrorText(String code, PlayerSnapshot challenger, PlayerSnapshot target,
                                    long amount, ThachDauConfig cfg, long now) {
        ThachDauConfig.Messages messages = cfg.messages;
        Map<String, String> vars = vars(
                "opponent", target.name(),
                "amount", Long.toString(amount),
                "min", Long.toString(cfg.duel.minAmount),
                "max", Long.toString(cfg.duel.maxAmount),
                "balance", Integer.toString(balances.balance(challenger.name())));
        Long until = cooldowns.get(NameKey.of(challenger.name()));
        if ("cooldown".equals(code) && until != null) {
            vars.put("seconds", Long.toString(Math.max(1L, (until - now + 999) / 1000)));
        }
        String template = switch (code) {
            case "closed" -> messages.errorModuleClosed;
            case "disabled" -> messages.errorDisabled;
            case "participate" -> messages.errorParticipate;
            case "bot" -> messages.errorBot;
            case "self" -> messages.errorSelf;
            case "offline" -> messages.errorOffline;
            case "gamemode" -> messages.errorGamemode;
            case "pvp" -> messages.errorPvpOff;
            case "amount" -> messages.errorAmount;
            case "insufficient" -> messages.errorInsufficient;
            case "busy_self" -> messages.errorBusySelf;
            case "busy_target" -> messages.errorBusyTarget;
            case "pending_self" -> messages.errorPendingSelf;
            case "pending_target" -> messages.errorPendingTarget;
            case "cooldown" -> messages.errorCooldown;
            default -> messages.errorBusy;
        };
        return DuelMessages.render(template, vars);
    }

    public Result accept(PlayerSnapshot target, PlayerSnapshot challenger) {
        long now = clock.getAsLong();
        ThachDauConfig cfg = config.get();
        ThachDauConfig.Messages messages = cfg.messages;
        if (!open || !cfg.enabled) {
            notifier.chat(target.name(), messages.errorModuleClosed);
            return Result.fail("closed");
        }
        String targetKey = NameKey.of(target.name());
        DuelInvite invite = invites.get(targetKey);
        if (invite == null) {
            notifier.chat(target.name(), messages.errorNoInvite);
            return Result.fail("no_invite");
        }
        if (invite.expired(now)) {
            invites.remove(targetKey);
            refreshInviteSnapshot();
            notifier.chat(target.name(), messages.errorInviteGone);
            notifier.chat(invite.challenger(), DuelMessages.render(messages.expiredChallenger,
                    vars("opponent", invite.challenged())));
            return Result.fail("expired");
        }
        if (!open || !cfg.enabled) {
            notifier.chat(target.name(), messages.errorModuleClosed);
            return Result.fail("closed");
        }
        if (!challenger.online()) {
            invites.remove(targetKey);
            refreshInviteSnapshot();
            notifier.chat(target.name(), messages.errorOfflineTarget);
            return Result.fail("offline");
        }
        if (!target.allowedToParticipate() || target.bot()
                || !NameKey.same(invite.challenged(), target.name())) {
            notifier.chat(target.name(), messages.errorParticipate);
            return Result.fail("participate");
        }
        if (!challenger.canFight() || !target.canFight()) {
            notifier.chat(target.name(), messages.errorGamemode);
            return Result.fail("gamemode");
        }
        if (!challenger.pvpAllowed() || !target.pvpAllowed()) {
            notifier.chat(target.name(), messages.errorPvpOff);
            return Result.fail("pvp");
        }

        long amount = invite.amount();
        if (!DuelMath.fitsInt(amount) || !DuelMath.fitsInt(DuelMath.pool(amount))) {
            notifier.chat(target.name(), messages.errorAmount);
            return Result.fail("amount");
        }
        int targetBalance = balances.balance(target.name());
        int challengerBalance = balances.balance(invite.challenger());
        if (targetBalance < amount) {
            notifier.chat(target.name(), DuelMessages.render(messages.errorInsufficient,
                    vars("amount", Long.toString(amount), "balance", Integer.toString(targetBalance))));
            return Result.fail("insufficient_target");
        }
        if (challengerBalance < amount) {
            invites.remove(targetKey);
            refreshInviteSnapshot();
            notifier.chat(target.name(), DuelMessages.render(messages.errorInsufficient,
                    vars("amount", Long.toString(amount),
                            "balance", Integer.toString(challengerBalance))));
            notifier.chat(invite.challenger(), DuelMessages.render(messages.errorInsufficient,
                    vars("amount", Long.toString(amount),
                            "balance", Integer.toString(challengerBalance))));
            return Result.fail("insufficient_challenger");
        }
        if (openDuelRow(target.name()) != null || openDuelRow(invite.challenger()) != null) {
            invites.remove(targetKey);
            refreshInviteSnapshot();
            notifier.chat(target.name(), messages.errorBusySelf);
            return Result.fail("busy");
        }

        long duelId;
        try {
            duelId = repository.inTransaction(() -> repository.insertDuel(invite.challenger(),
                    invite.challenged(), (int) amount, now));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong tao duoc tran ({})", e.toString());
            notifier.chat(target.name(), messages.errorBusy);
            return Result.fail("error");
        }

        String stakeResult = stakeBoth(duelId, invite, now);
        if (stakeResult != null) {
            notifier.chat(target.name(), "insufficient_target".equals(stakeResult)
                    ? DuelMessages.render(messages.errorInsufficient, vars("amount",
                    Long.toString(amount), "balance", Integer.toString(targetBalance)))
                    : messages.errorBusy);
            return Result.fail(stakeResult);
        }

        long endsAt = now + cfg.duel.durationMinutes * 60_000L;
        boolean activated;
        try {
            activated = repository.inTransaction(() -> repository.activate(duelId, now, endsAt));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong kich hoat duoc tran ({})", e.toString());
            activated = false;
        }
        if (!activated) {
            abortDuel(duelId, now, DuelReason.ACTIVATE_FAILED);
            notifier.chat(target.name(), messages.errorBusy);
            return Result.fail("activate");
        }

        displayNames.put(duelId, new String[]{invite.challenger(), invite.challenged()});
        invites.remove(targetKey);
        refreshInviteSnapshot();
        cooldowns.remove(NameKey.of(invite.challenger()));

        long pool = DuelMath.pool(amount);
        String text = DuelMessages.render(messages.acceptedBroadcast, vars(
                "challenger", invite.challenger(),
                "challenged", invite.challenged(),
                "prize", Long.toString(DuelMath.prize(pool, cfg.duel.feePercent)),
                "amount", Long.toString(amount)));
        notifier.broadcast(text);
        notifier.sound(invite.challenger(), SoundSlot.ACCEPTED);
        notifier.sound(invite.challenged(), SoundSlot.ACCEPTED);
        notifier.startBossbar(invite.challenger(), invite.challenged(), endsAt, now);
        notifier.startBossbar(invite.challenged(), invite.challenger(), endsAt, now);

        List<DuelEvent> queued = stakingEvents.remove(duelId);
        if (queued != null) {
            events.addAll(queued);
        }
        String cancelActor = pendingCancels.remove(duelId);
        if (cancelActor != null) {
            DuelRow row = findDuel(duelId);
            if (row != null) {
                draw(row, DuelReason.ADMIN, now);
                audit.record(cancelActor, "thachdau_cancel", invite.challenged(),
                        "duel=" + duelId, "OK");
            }
        }
        refreshViews();
        audit.record(invite.challenger(), "thachdau_accept", invite.challenged(),
                "duel=" + duelId + " amount=" + amount + " pool=" + pool, "OK");
        return Result.ok(duelId);
    }

    /** Tru cuoc ca hai ben; tra ve ma loi hoac null khi thanh cong. */
    private String stakeBoth(long duelId, DuelInvite invite, long now) {
        DuelMoney.Outcome first = DuelMoney.applyOnce(repository, points, invite.challenger(),
                -invite.amount(), DuelKeys.REASON_STAKE,
                DuelKeys.stake(duelId, invite.challenger()), ACTOR);
        if (first == DuelMoney.Outcome.ERROR) {
            abortDuel(duelId, now, DuelReason.STAKE_FAILED);
            return "insufficient_challenger";
        }
        try {
            repository.inTransaction(() -> repository.markStake(duelId, DuelSide.A, invite.amount()));
        } catch (Exception e) {
            abortDuel(duelId, now, DuelReason.STAKE_FAILED);
            return "error";
        }
        DuelMoney.Outcome second = DuelMoney.applyOnce(repository, points, invite.challenged(),
                -invite.amount(), DuelKeys.REASON_STAKE,
                DuelKeys.stake(duelId, invite.challenged()), ACTOR);
        if (second == DuelMoney.Outcome.ERROR) {
            abortDuel(duelId, now, DuelReason.STAKE_FAILED);
            return "insufficient_target";
        }
        try {
            repository.inTransaction(() -> repository.markStake(duelId, DuelSide.B, invite.amount()));
        } catch (Exception e) {
            abortDuel(duelId, now, DuelReason.STAKE_FAILED);
            return "error";
        }
        return null;
    }

    /** Huy mot tran chua bat dau: hoan tien da tru roi chuyen CANCELLED. */
    private void abortDuel(long duelId, long now, DuelReason reason) {
        DuelRow row = findDuel(duelId);
        if (row == null) {
            return;
        }
        if (!refundAll(row)) {
            LOGGER.error("[RankQuest] thachdau: hoan tien that bai cho tran #{}", duelId);
            return;
        }
        try {
            repository.inTransaction(() -> repository.cancel(duelId, reason.name(), now));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong huy duoc tran #{} ({})", duelId, e.toString());
        }
        audit.record(ACTOR, "thachdau_abort", "-",
                "duel=" + duelId + " reason=" + reason.name(), "OK");
    }

    public Result reject(PlayerSnapshot target) {
        if (!open || !config.get().enabled) {
            notifier.chat(target.name(), config.get().messages.errorModuleClosed);
            return Result.fail("closed");
        }
        DuelInvite invite = invites.remove(NameKey.of(target.name()));
        if (invite == null) {
            notifier.chat(target.name(), config.get().messages.errorNoInvite);
            return Result.fail("no_invite");
        }
        ThachDauConfig.Messages messages = config.get().messages;
        notifier.chat(target.name(), DuelMessages.render(messages.rejectedChallenged,
                vars("opponent", invite.challenger())));
        notifier.chat(invite.challenger(), DuelMessages.render(messages.rejectedChallenger,
                vars("opponent", target.name())));
        notifier.sound(invite.challenger(), SoundSlot.REJECTED);
        refreshInviteSnapshot();
        return Result.ok(0L);
    }

    /** Nguoi thach tu rut loi moi da gui. */
    public Result cancelOutgoing(PlayerSnapshot challenger) {
        if (!open || !config.get().enabled) {
            notifier.chat(challenger.name(), config.get().messages.errorModuleClosed);
            return Result.fail("closed");
        }
        String key = NameKey.of(challenger.name());
        DuelInvite found = null;
        for (DuelInvite invite : invites.values()) {
            if (invite.challengerKey().equals(key)) {
                found = invite;
                break;
            }
        }
        if (found == null) {
            notifier.chat(challenger.name(), config.get().messages.errorNoInvite);
            return Result.fail("no_invite");
        }
        invites.remove(found.challengedKey());
        refreshInviteSnapshot();
        ThachDauConfig.Messages messages = config.get().messages;
        notifier.chat(challenger.name(), messages.cancelled);
        notifier.chat(found.challenged(), DuelMessages.render(messages.expiredChallenged,
                vars("opponent", found.challenger())));
        return Result.ok(0L);
    }

    private void expireInvites(long now) {
        Iterator<Map.Entry<String, DuelInvite>> iterator = invites.entrySet().iterator();
        while (iterator.hasNext()) {
            DuelInvite invite = iterator.next().getValue();
            if (!invite.expired(now)) {
                continue;
            }
            iterator.remove();
            ThachDauConfig.Messages messages = config.get().messages;
            notifier.chat(invite.challenger(), DuelMessages.render(messages.expiredChallenger,
                    vars("opponent", invite.challenged())));
            notifier.chat(invite.challenged(), DuelMessages.render(messages.expiredChallenged,
                    vars("opponent", invite.challenger())));
        }
        refreshInviteSnapshot();
    }

    private void expireCooldowns(long now) {
        cooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    // ---------------- admin ----------------

    public Result adminCancel(String player, String actor) {
        DuelRow row = openDuelRow(player);
        if (row == null) {
            return Result.fail("not_found");
        }
        long now = clock.getAsLong();
        if (row.state() == DuelState.ACTIVE) {
            draw(row, DuelReason.ADMIN, now);
            audit.record(actor, "thachdau_cancel", player, "duel=" + row.id(), "OK");
            return Result.ok(row.id());
        }
        pendingCancels.put(row.id(), actor);
        audit.record(actor, "thachdau_cancel_pending", player, "duel=" + row.id(), "OK");
        return new Result(true, "queued", row.id());
    }

    // ---------------- quyet dinh ket qua ----------------

    private void finish(DuelRow row, String winner, String loser, DuelReason reason, long now) {
        ThachDauConfig cfg = config.get();
        ThachDauConfig.Messages messages = cfg.messages;
        long pool = row.totalStake();
        long fee = DuelMath.fee(pool, cfg.duel.feePercent);
        long prize = pool - fee;
        if (!DuelMath.fitsInt(pool) || !DuelMath.fitsInt(prize) || !DuelMath.fitsInt(fee)) {
            abortDuel(row.id(), now, DuelReason.STAKE_FAILED);
            notifier.adminAlert("§c[Thách đấu] trận #" + row.id()
                    + " vượt giới hạn Point, đã huỷ và hoàn tiền");
            return;
        }
        boolean updated;
        try {
            updated = repository.inTransaction(() -> repository.finish(row.id(),
                    NameKey.of(winner), NameKey.of(loser), reason.name(), fee, prize, now));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong chot duoc tran #{} ({})", row.id(), e.toString());
            return;
        }
        if (!updated) {
            return;
        }
        boolean paid = false;
        if (prize > 0) {
            DuelMoney.Outcome outcome = DuelMoney.applyOnce(repository, points, winner, prize,
                    DuelKeys.REASON_PRIZE, DuelKeys.prize(row.id(), winner), ACTOR);
            if (outcome == DuelMoney.Outcome.ERROR) {
                alertUnpaid(row);
            } else {
                try {
                    repository.inTransaction(() -> repository.markPrizePaid(row.id(), prize));
                    paid = true;
                    unpaidAlerted.remove(row.id());
                } catch (Exception e) {
                    LOGGER.error("[RankQuest] thachdau: khong ghi duoc prize_paid ({})", e.toString());
                }
            }
        } else {
            paid = true;
        }

        String winnerName = displayName(row, winner);
        String loserName = displayName(row, loser);
        boolean winnerIsChallenger = NameKey.same(winner, row.challenger());
        Map<String, String> vars = vars(
                "winner", winnerName,
                "loser", loserName,
                "prize", Long.toString(prize),
                "stake", Long.toString(row.amount()),
                "reason", reason.text(messages),
                "challenger", displayName(row, row.challenger()),
                "challenged", displayName(row, row.challenged()));
        notifier.chat(winnerName, DuelMessages.render(
                winnerIsChallenger ? messages.winChallenger : messages.winChallenged, vars));
        notifier.chat(loserName, DuelMessages.render(
                reason == DuelReason.KILLED_BY_OPPONENT ? messages.loseKilled : messages.lose,
                vars));
        notifier.sound(winnerName, SoundSlot.WIN);
        notifier.sound(loserName, SoundSlot.LOSE);
        notifier.stopBossbar(winnerName);
        notifier.stopBossbar(loserName);
        if (cfg.duel.broadcastResult) {
            notifier.broadcast(DuelMessages.render(messages.broadcastResult, vars));
            notifier.broadcastSound(SoundSlot.BROADCAST);
        }
        audit.record(ACTOR, "thachdau_finish", winner + ">" + loser,
                "duel=" + row.id() + " pool=" + pool + " fee=" + fee + " prize=" + prize
                        + " paid=" + paid + " reason=" + reason.name(), "OK");
        audit.record(ACTOR, "thachdau_fee", "-",
                "duel=" + row.id() + " fee=" + fee, "OK");
        displayNames.remove(row.id());
        refreshViews();
    }

    private void draw(DuelRow row, DuelReason reason, long now) {
        if (!refundAll(row)) {
            retryPending = true;
            notifier.adminAlert("§c[Thách đấu] trận #" + row.id()
                    + " chưa hoàn được tiền, sẽ thử lại");
            return;
        }
        boolean updated;
        try {
            updated = repository.inTransaction(
                    () -> repository.markDraw(row.id(), reason.name(), now));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong chot hoa duoc tran #{} ({})", row.id(),
                    e.toString());
            return;
        }
        if (!updated) {
            return;
        }
        ThachDauConfig.Messages messages = config.get().messages;
        Map<String, String> vars = vars(
                "reason", reason.text(messages),
                "stake", Long.toString(row.amount()),
                "winner", "-",
                "loser", "-",
                "prize", "0");
        String challengerName = displayName(row, row.challenger());
        String challengedName = displayName(row, row.challenged());
        notifier.chat(challengerName, DuelMessages.render(messages.draw, vars));
        notifier.chat(challengedName, DuelMessages.render(messages.draw, vars));
        displayNames.remove(row.id());
        notifier.sound(challengerName, SoundSlot.DRAW);
        notifier.sound(challengedName, SoundSlot.DRAW);
        notifier.stopBossbar(challengerName);
        notifier.stopBossbar(challengedName);
        audit.record(ACTOR, "thachdau_draw", row.challenger() + "=" + row.challenged(),
                "duel=" + row.id() + " reason=" + reason.name(), "OK");
        refreshViews();
    }

    /** Hoan cuoc cho cac ben da bi tru ma chua hoan. */
    private boolean refundAll(DuelRow row) {
        for (DuelSide side : DuelSide.values()) {
            long staked = row.stakeOf(side);
            if (staked <= 0 || row.refundOf(side) > 0) {
                continue;
            }
            String player = row.nameOf(side);
            DuelMoney.Outcome outcome = DuelMoney.applyOnce(repository, points, player, staked,
                    DuelKeys.REASON_REFUND, DuelKeys.refund(row.id(), player), ACTOR);
            if (outcome == DuelMoney.Outcome.ERROR) {
                return false;
            }
            try {
                repository.inTransaction(() -> repository.markRefund(row.id(), side, staked));
            } catch (Exception e) {
                LOGGER.error("[RankQuest] thachdau: khong ghi duoc refund ({})", e.toString());
                return false;
            }
        }
        return true;
    }

    // ---------------- truy van ----------------

    public DuelRow openDuelOf(String player) {
        return openDuelRow(player);
    }

    public Optional<DuelRow> latestDuel() {
        try {
            return repository.inTransaction(() -> {
                List<DuelRow> rows = repository.recentDuels(1);
                return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
            });
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** Doc duoc tu bat ky thread nao (ban sao volatile). */
    public Optional<DuelInvite> pendingInvite(String target) {
        String key = NameKey.of(target);
        for (DuelInvite invite : inviteSnapshot) {
            if (invite.challengedKey().equals(key)) {
                return Optional.of(invite);
            }
        }
        return Optional.empty();
    }

    public int pendingInviteCount() {
        return inviteSnapshot.size();
    }

    /** Nguoi nay dang co loi moi cho (gui hoac nhan) - doc tu snapshot. */
    public boolean isPending(String player) {
        String key = NameKey.of(player);
        for (DuelInvite invite : inviteSnapshot) {
            if (invite.challengerKey().equals(key) || invite.challengedKey().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** Nguoi nay dang trong tran mo - doc tu snapshot. */
    public boolean isBusy(String player) {
        for (ActiveView view : activeViews) {
            if (NameKey.same(player, view.challenger()) || NameKey.same(player, view.challenged())) {
                return true;
            }
        }
        return false;
    }

    private DuelRow openDuelRow(String player) {
        if (player == null || player.isBlank()) {
            return null;
        }
        try {
            return repository.inTransaction(() -> repository.openDuelOf(player).orElse(null));
        } catch (Exception e) {
            return null;
        }
    }

    private DuelRow findDuel(long duelId) {
        try {
            return repository.inTransaction(() -> repository.findDuel(duelId).orElse(null));
        } catch (Exception e) {
            return null;
        }
    }

    private boolean hasOutgoingInvite(String challengerKey) {
        for (DuelInvite invite : invites.values()) {
            if (invite.challengerKey().equals(challengerKey)) {
                return true;
            }
        }
        return false;
    }

    private void refreshViews() {
        try {
            List<DuelRow> rows = repository.inTransaction(repository::activeDuels);
            List<ActiveView> views = new ArrayList<>(rows.size());
            for (DuelRow row : rows) {
                views.add(new ActiveView(row.id(), displayName(row, row.challenger()),
                        displayName(row, row.challenged()),
                        row.amount(), row.startsAt() == null ? 0L : row.startsAt(),
                        row.endsAt() == null ? 0L : row.endsAt()));
            }
            activeViews = List.copyOf(views);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] thachdau: khong cap nhat duoc danh sach tran ({})",
                    e.toString());
        }
    }

    private void refreshInviteSnapshot() {
        inviteSnapshot = List.copyOf(invites.values());
    }

    /** Ten hien thi theo hoa/thuong goc; DB chi luu ten chuan hoa. */
    private String displayName(DuelRow row, String name) {
        String[] names = displayNames.get(row.id());
        if (names != null) {
            if (NameKey.same(name, row.challenger())) {
                return names[0];
            }
            if (NameKey.same(name, row.challenged())) {
                return names[1];
            }
        }
        return name;
    }

    private static Map<String, String> vars(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }
}
