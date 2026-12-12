package com.rankquest.taixiu;

import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class BetService {

    public enum Status {
        ACCEPTED,
        DISABLED,
        NO_SESSION,
        LOCKED,
        PERMISSION_DENIED,
        INVALID_AMOUNT,
        DUPLICATE,
        COOLDOWN,
        RECOVERY_PENDING,
        POOL_LIMIT,
        BANK_CLOSED,
        EXPOSURE_LIMIT,
        DAILY_LIMIT,
        INSUFFICIENT_POINTS,
        ERROR
    }

    public record Result(Status status, long sessionId, long amount) {
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private final TaiXiuRepository repository;
    private final PointLedger points;
    private final Supplier<TaiXiuConfig> configSupplier;
    private final Predicate<String> canParticipate;
    private final TaiXiuNotifier notifier;
    private final DisplayBus display;
    private final LongSupplier clock;
    private final BiConsumer<String, String> largeBetAudit;
    private final ConcurrentHashMap<String, Long> lastAttemptAt = new ConcurrentHashMap<>();

    public BetService(TaiXiuRepository repository, PointLedger points,
                      Supplier<TaiXiuConfig> configSupplier,
                      Predicate<String> canParticipate, TaiXiuNotifier notifier,
                      DisplayBus display, LongSupplier clock,
                      BiConsumer<String, String> largeBetAudit) {
        this.repository = Objects.requireNonNull(repository);
        this.points = Objects.requireNonNull(points);
        this.configSupplier = Objects.requireNonNull(configSupplier);
        this.canParticipate = Objects.requireNonNull(canParticipate);
        this.notifier = Objects.requireNonNull(notifier);
        this.display = Objects.requireNonNull(display);
        this.clock = Objects.requireNonNull(clock);
        this.largeBetAudit = Objects.requireNonNull(largeBetAudit);
    }

    public Result bet(String playerName, String side, long amount) {
        requireDbThread();
        String playerKey = NameKey.of(playerName);
        if (playerKey.isEmpty()) {
            return result(Status.PERMISSION_DENIED, 0, amount);
        }

        TaiXiuConfig config = Objects.requireNonNull(configSupplier.get());
        config.validate();
        long now = clock.getAsLong();
        Long previousAttempt = lastAttemptAt.put(playerKey, now);
        if (previousAttempt != null && now >= previousAttempt
                && now - previousAttempt < config.bet.attemptCooldownMs) {
            return result(Status.COOLDOWN, 0, amount);
        }
        if (!canParticipate.test(playerKey)) {
            return result(Status.PERMISSION_DENIED, 0, amount);
        }
        if (!("TAI".equals(side) || "XIU".equals(side))
                || amount < config.bet.min || amount > config.bet.max
                || amount > Integer.MAX_VALUE) {
            return result(Status.INVALID_AMOUNT, 0, amount);
        }
        try {
            if (!config.enabled || !"on".equalsIgnoreCase(
                    repository.setting("state").orElse("on"))) {
                return result(Status.DISABLED, 0, amount);
            }
            if (!repository.listBetsInStatus("PENDING").isEmpty()) {
                return result(Status.RECOVERY_PENDING, 0, amount);
            }

            TaiXiuRepository.SessionRecord session = repository.latestSession().orElse(null);
            if (session == null || !"OPEN".equals(session.state())) {
                return result(Status.NO_SESSION, session == null ? 0 : session.id(), amount);
            }
            if (now >= session.lockAt()) {
                return result(Status.LOCKED, session.id(), amount);
            }
            if (repository.findBet(session.id(), playerKey).isPresent()) {
                return result(Status.DUPLICATE, session.id(), amount);
            }
            List<TaiXiuRepository.BetRecord> bets = repository.listBets(session.id(), null);

            long totalPool = sum(bets, null);
            if (Math.addExact(totalPool, amount) > config.bet.maxSessionPool) {
                return result(Status.POOL_LIMIT, session.id(), amount);
            }
            long totalTai = sum(bets, "TAI");
            long totalXiu = sum(bets, "XIU");
            long activeStake = sum(bets.stream()
                    .filter(bet -> "ACTIVE".equals(bet.status())).toList(), null);
            long bank = repository.bankBalance();
            if (bank <= config.bank.minOpenBalance) {
                return result(Status.BANK_CLOSED, session.id(), amount);
            }
            long exposure = Math.subtractExact(bank, activeStake);
            long nextTai = "TAI".equals(side) ? Math.addExact(totalTai, amount) : totalTai;
            long nextXiu = "XIU".equals(side) ? Math.addExact(totalXiu, amount) : totalXiu;
            if (Math.abs(Math.subtractExact(nextTai, nextXiu)) > exposure) {
                return result(Status.EXPOSURE_LIMIT, session.id(), amount);
            }
            Math.addExact(bank, amount);
            if (!withinDailyLoss(config, amount, now)) {
                return result(Status.DAILY_LIMIT, session.id(), amount);
            }

            repository.inTransaction(() -> {
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        session.id(), playerKey, side, amount, "PENDING", now));
                return null;
            });

            String idempotencyKey = "taixiu:bet:" + session.id() + ":" + playerKey;
            boolean debited;
            try {
                debited = points.addDirect(playerKey, -(int) amount, "taixiu.bet",
                        idempotencyKey, "taixiu");
            } catch (Exception e) {
                LOGGER.error("[RankQuest] Tai Xiu debit outcome uncertain; PENDING bet retained");
                notifier.adminAlert(TaiXiuMessages.PREFIX
                        + "§cGiao dịch cược chưa xác định; đang chờ khôi phục.");
                return result(Status.ERROR, session.id(), amount);
            }
            if (!debited) {
                repository.inTransaction(() -> {
                    repository.deletePendingBet(session.id(), playerKey);
                    return null;
                });
                return result(Status.INSUFFICIENT_POINTS, session.id(), amount);
            }
            repository.inTransaction(() -> {
                if (!repository.activatePendingBet(session.id(), playerKey)) {
                    throw new SQLException("Pending Tai Xiu bet disappeared after debit");
                }
                repository.adjustBank(amount, "BET", idempotencyKey, playerKey, now);
                return null;
            });

            notifier.send(playerKey, TaiXiuMessages.BET_ACCEPTED);
            notifier.playSoundTo(playerKey, TaiXiuNotifier.Sound.BET_ACCEPTED);
            List<TaiXiuRepository.BetRecord> activeBets =
                    repository.listBets(session.id(), "ACTIVE");
            try {
                display.publishSession(session, activeBets, config.enabled, false, now);
            } catch (RuntimeException e) {
                LOGGER.warn("[RankQuest] Tai Xiu display publish failed; next tick will refresh");
            }
            if (amount >= config.limits.alertBet) {
                largeBetAudit.accept(playerKey, "session=" + session.id() + ",amount=" + amount);
                notifier.adminAlert(TaiXiuMessages.PREFIX + "§eCược lớn: " + playerKey
                        + " cược " + amount + " Point.");
                LOGGER.info("[RankQuest] Tai Xiu large bet alert; session={}, amount={}",
                        session.id(), amount);
            }
            return result(Status.ACCEPTED, session.id(), amount);
        } catch (ArithmeticException | SQLException e) {
            LOGGER.error("[RankQuest] Tai Xiu bet rejected because a ledger calculation failed");
            notifier.send(playerKey, TaiXiuMessages.PREFIX
                    + "§cKhông thể xử lý cược lúc này, hãy thử lại sau.");
            return result(Status.ERROR, 0, amount);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] Tai Xiu bet failed unexpectedly");
            notifier.adminAlert(TaiXiuMessages.PREFIX
                    + "§cĐặt cược gặp lỗi; kiểm tra nhật ký máy chủ.");
            return result(Status.ERROR, 0, amount);
        }
    }

    private boolean withinDailyLoss(TaiXiuConfig config, long stake, long now)
            throws SQLException {
        if (config.limits.dailyLossLimit == 0) {
            return true;
        }
        ZoneId zone = ZoneId.of(config.timezone);
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
        long activeStake = repository.listBetsInStatus("ACTIVE").stream()
                .mapToLong(TaiXiuRepository.BetRecord::amount).reduce(0L, Math::addExact);
        long dailyNet = Math.addExact(repository.dailyNetLoss(dayStart), activeStake);
        return Math.addExact(dailyNet, stake) <= config.limits.dailyLossLimit;
    }

    private static long sum(List<TaiXiuRepository.BetRecord> bets, String side) {
        return bets.stream()
                .filter(bet -> side == null || side.equals(bet.side()))
                .mapToLong(TaiXiuRepository.BetRecord::amount)
                .reduce(0L, Math::addExact);
    }

    private static Result result(Status status, long sessionId, long amount) {
        return new Result(status, sessionId, amount);
    }

    private void requireDbThread() {
        if (!repository.isDbThread()) {
            throw new IllegalStateException("Tai Xiu bets must run on the DB thread");
        }
    }
}
