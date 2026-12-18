package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaiXiuEngineTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    @Test
    void emptySessionRenewsSameIdAndSeedAndRateLimitsNotice(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            TaiXiuConfig config = shortConfig(true);
            AtomicLong clock = new AtomicLong(1_000_000L);
            TestNotifier notifier = new TestNotifier();
            TaiXiuEngine engine = engine(repository, db, config, clock, notifier,
                    TaiXiuEventPublisher.DISABLED, new FixedSecureRandom());

            var opened = db.sync(engine::advance);
            var first = db.sync(repository::latestSession).orElseThrow();
            assertEquals(TaiXiuEngine.AdvanceStatus.OPENED, opened.status());
            assertEquals(1, first.id());

            clock.set(first.lockAt());
            assertEquals(TaiXiuEngine.AdvanceStatus.RENEWED_EMPTY,
                    db.sync(engine::advance).status());
            var renewed = db.sync(repository::latestSession).orElseThrow();
            assertEquals(first.id(), renewed.id());
            assertEquals(first.seed(), renewed.seed());
            assertEquals(first.seedHash(), renewed.seedHash());
            assertEquals(first.closesAt() + 10_000L, renewed.closesAt());

            clock.set(renewed.lockAt());
            db.sync(engine::advance);
            var renewedAgain = db.sync(repository::latestSession).orElseThrow();
            assertEquals(first.id(), renewedAgain.id());
            assertEquals(first.seedHash(), renewedAgain.seedHash());
            assertEquals(1, notifier.messages.stream()
                    .filter(message -> message.contains("chưa có ai cược")).count());
            assertEquals(0, repository.inTransaction(
                    () -> scalarInt(db, "SELECT COUNT(*) FROM taixiu_outbox")));
        } finally {
            db.close();
        }
    }

    @Test
    void emptySessionCatchesUpAfterLongOfflineAndAcceptsBets(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            EconomyManager economy = new EconomyManager(db);
            db.sync(() -> economy.addDirect("Jok", 1_000, "test.seed", "test:seed:jok", "test"));
            TaiXiuConfig config = shortConfig(true);
            AtomicLong clock = new AtomicLong(1_000_000L);
            PointLedger ledger = (name, amount, reason, key, actor) ->
                    economy.addDirect(name, amount, reason, key, actor).ok();
            TaiXiuEngine engine = new TaiXiuEngine(repository, ledger, () -> config,
                    TaiXiuEventPublisher.DISABLED, TaiXiuNotifier.NOOP, new DisplayBus(),
                    clock::get, new FixedSecureRandom());
            BetService bets = new BetService(repository, ledger, () -> config, name -> true,
                    TaiXiuNotifier.NOOP, new DisplayBus(), clock::get, (name, detail) -> { });

            assertEquals(TaiXiuEngine.AdvanceStatus.OPENED, db.sync(engine::advance).status());
            var first = db.sync(repository::latestSession).orElseThrow();

            // Server offline 1 gio sau khi phien trong da khoa cua cu.
            long offlineNow = first.lockAt() + 3_600_000L;
            clock.set(offlineNow);
            assertEquals(TaiXiuEngine.AdvanceStatus.RENEWED_EMPTY, db.sync(engine::advance).status());
            var renewed = db.sync(repository::latestSession).orElseThrow();
            assertEquals(first.id(), renewed.id());
            assertTrue(renewed.lockAt() > offlineNow, "phai mo lai cua cuoc ngay sau khi catch-up");
            assertEquals(1_000L, renewed.closesAt() - renewed.lockAt());
            assertTrue(renewed.lockAt() - offlineNow <= 10_000L,
                    "khong duoc cong tung chu ky mot, phai nhay thang qua");

            // Tick tiep theo khong duoc renew tiep.
            assertEquals(TaiXiuEngine.AdvanceStatus.IDLE, db.sync(engine::advance).status());
            assertEquals(renewed.lockAt(), db.sync(repository::latestSession).orElseThrow().lockAt());

            // Sau catch-up van dat cuoc duoc ngay truoc khi khoa.
            clock.set(renewed.lockAt() - 100L);
            assertEquals(BetService.Status.ACCEPTED,
                    db.sync(() -> bets.bet("Jok", "TAI", 100)).status());
        } finally {
            db.close();
        }
    }

    @Test
    void payoutRetryAfterPointCommitDoesNotPayTwiceAndTaxIsCorrect(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            EconomyManager economy = new EconomyManager(db);
            db.sync(() -> economy.addDirect("Jok", 1_000, "test.seed", "test:seed:jok", "test"));
            TaiXiuConfig config = shortConfig(false);
            AtomicLong clock = new AtomicLong(2_000_000L);
            seedOpenSession(repository, 1, clock.get(), 100, "Jok", "XIU");
            clock.addAndGet(10_000L);
            db.sync(() -> economy.addDirect("Jok", -100, "taixiu.bet",
                    "taixiu:bet:1:jok", "taixiu"));

            AtomicBoolean crashAfterPointCommit = new AtomicBoolean(true);
            PointLedger pointLedger = (name, amount, reason, key, actor) -> {
                boolean credited = economy.addDirect(name, amount, reason, key, actor).ok();
                if ("taixiu.payout".equals(reason) && crashAfterPointCommit.getAndSet(false)) {
                    throw new IllegalStateException("simulated crash after core commit");
                }
                return credited;
            };
            TaiXiuEngine engine = new TaiXiuEngine(repository, pointLedger, () -> config,
                    TaiXiuEventPublisher.DISABLED, TaiXiuNotifier.NOOP,
                    new DisplayBus(), clock::get, new FixedSecureRandom());

            var first = db.sync(engine::advance);
            assertEquals(TaiXiuEngine.AdvanceStatus.WAITING_FOR_PAYOUT, first.status(),
                    first + " / " + db.sync(() -> repository.findSession(1).orElseThrow())
                            + " / " + db.sync(() -> repository.listBets(1, null)));
            assertEquals(1_095, economy.balanceSync("Jok"));
            assertEquals("WON", db.sync(() ->
                    repository.findBet(1, "Jok").orElseThrow().status()));
            assertEquals(10_100, db.sync(repository::bankBalance));

            var second = db.sync(engine::advance);
            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, second.status());
            assertEquals(1_095, economy.balanceSync("Jok"));
            assertEquals(9_905, db.sync(repository::bankBalance));
            var settled = db.sync(() -> repository.findSession(1).orElseThrow());
            assertEquals("SETTLED", settled.state());
            assertEquals(5, db.sync(() ->
                    repository.findBet(1, "Jok").orElseThrow().tax()));
            assertEquals(TaiXiuEngine.VerifyStatus.MATCH,
                    db.sync(() -> engine.verify(1).status()));

            db.sync(engine::advance);
            assertEquals(1_095, economy.balanceSync("Jok"));
        } finally {
            db.close();
        }
    }

    @Test
    void settlementKeepsSeedPrivateUntilVerifyAndWaitsBeforeOpeningNextSession(
            @TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            long openedAt = 2_500_000L;
            seedOpenSession(repository, 1, openedAt, 100, "Jok", "TAI");
            TaiXiuConfig config = shortConfig(true);
            config.session.nextSessionDelaySeconds = 15;
            // test cu cua hanh vi exposeSeed=true: giu nguyen noi dung kiem tra
            config.fairness.exposeSeed = true;
            AtomicLong clock = new AtomicLong(openedAt + 1_000L);
            TestNotifier notifier = new TestNotifier();
            TaiXiuEngine engine = engine(repository, db, config, clock, notifier,
                    TaiXiuEventPublisher.DISABLED, new FixedSecureRandom());

            assertEquals(TaiXiuEngine.AdvanceStatus.IDLE, db.sync(engine::advance).status());
            assertEquals(100, notifier.bossbarUpdates.getLast().taiStake());
            assertEquals(0, notifier.bossbarUpdates.getLast().xiuStake());
            assertEquals(openedAt + 1_000L, notifier.bossbarUpdates.getLast().now());
            assertFalse(notifier.messages.stream().anyMatch(message -> message.contains(SEED)));

            clock.set(openedAt + 10_000L);
            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, db.sync(engine::advance).status());
            assertTrue(notifier.messages.stream().anyMatch(message ->
                    message.contains("đã tất toán") && message.contains("/taixiu verify 1")));
            assertFalse(notifier.messages.stream().anyMatch(message -> message.contains(SEED)));
            var verification = db.sync(() -> engine.verify(1));
            assertEquals(TaiXiuEngine.VerifyStatus.MATCH, verification.status());
            assertEquals(SEED, verification.session().seedRevealed());
            assertTrue(notifier.sounds.contains(TaiXiuNotifier.Sound.BETTING_LOCKED));
            assertTrue(notifier.sounds.contains(TaiXiuNotifier.Sound.RESULT));
            assertEquals(Long.toString(openedAt + 25_000L),
                    db.sync(() -> repository.setting("next_session_open_at").orElseThrow()));

            TaiXiuEngine restartedEngine = engine(repository, db, config, clock, notifier,
                    TaiXiuEventPublisher.DISABLED, new FixedSecureRandom());
            assertEquals(TaiXiuEngine.AdvanceStatus.WAITING_FOR_SESSION,
                    db.sync(restartedEngine::advance).status());
            clock.addAndGet(14_999L);
            assertEquals(TaiXiuEngine.AdvanceStatus.WAITING_FOR_SESSION,
                    db.sync(restartedEngine::advance).status());
            clock.incrementAndGet();
            assertEquals(TaiXiuEngine.AdvanceStatus.OPENED,
                    db.sync(restartedEngine::advance).status());
            var next = db.sync(repository::latestSession).orElseThrow();
            assertEquals(2, next.id());
            assertEquals(openedAt + 25_000L, next.createdAt());
            assertTrue(db.sync(() -> repository.setting("next_session_open_at").isEmpty()));
            assertTrue(notifier.sounds.contains(TaiXiuNotifier.Sound.SESSION_OPENED));
        } finally {
            db.close();
        }
    }

    @Test
    void recoveryActivatesOnlyWhenMatchingCoreDebitExists(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            EconomyManager economy = new EconomyManager(db);
            db.sync(() -> economy.addDirect("Jok", 1_000, "test.seed", "test:seed:jok", "test"));
            long now = 3_000_000L;
            db.sync(() -> economy.addDirect("Jok", -250, "taixiu.bet",
                    "taixiu:bet:1:jok", "taixiu"));
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(10_000, "system", now);
                repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, now, now + 10_000, now + 9_000));
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        1, "Jok", "TAI", 250, "PENDING", now));
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        1, "Mia", "XIU", 100, "PENDING", now));
                return null;
            });
            TaiXiuConfig config = shortConfig(false);
            AtomicLong clock = new AtomicLong(now + 1_000);
            TaiXiuEngine engine = engine(repository, db, config, clock, new TestNotifier(),
                    TaiXiuEventPublisher.DISABLED, new FixedSecureRandom());

            var result = db.sync(engine::advance);
            assertEquals(TaiXiuEngine.AdvanceStatus.IDLE, result.status());
            assertEquals(750, economy.balanceSync("Jok"));
            assertEquals(10_250, db.sync(repository::bankBalance));
            assertEquals("ACTIVE", db.sync(() ->
                    repository.findBet(1, "Jok").orElseThrow().status()));
            assertTrue(db.sync(() -> repository.findBet(1, "Mia").isEmpty()));

            db.sync(engine::advance);
            assertEquals(750, economy.balanceSync("Jok"));
            assertEquals(10_250, db.sync(repository::bankBalance));
        } finally {
            db.close();
        }
    }

    @Test
    void failedSettledOutboxInsertRollsBackSettlementState(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            long now = 4_000_000L;
            seedOpenSession(repository, 1, now, 100, "Jok", "TAI");
            AtomicLong clock = new AtomicLong(now + 10_000L);
            TestEvents events = new TestEvents(Set.of("session.settled"), true);
            TaiXiuEngine engine = engine(repository, db, shortConfig(false), clock,
                    new TestNotifier(), events, new FixedSecureRandom());

            assertThrows(ExecutionException.class, () -> db.sync(engine::advance));
            assertEquals("RESULTED", db.sync(() ->
                    repository.findSession(1).orElseThrow().state()));
            assertEquals(0, repository.inTransaction(
                    () -> scalarInt(db, "SELECT COUNT(*) FROM taixiu_outbox")));

            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, db.sync(engine::advance).status());
            assertEquals("SETTLED", db.sync(() ->
                    repository.findSession(1).orElseThrow().state()));
            assertEquals(1, repository.inTransaction(
                    () -> scalarInt(db, "SELECT COUNT(*) FROM taixiu_outbox")));
        } finally {
            db.close();
        }
    }

    @Test
    void failedSettlementDoesNotConsumeRuntimeDurationOverride(@TempDir java.nio.file.Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            long now = 4_500_000L;
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(10_000, "system", now);
                repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, now, now + 10_000, now + 9_000));
                repository.recordSessionResult(1, ProvablyFair.fromDice(3, 2, 2), false, now + 10_000);
                return null;
            });
            AtomicLong clock = new AtomicLong(now + 10_000L);
            TestEvents events = new TestEvents(
                    Set.of("session.settled", "session.opened"), true);
            TaiXiuEngine engine = engine(repository, db, shortConfig(true), clock,
                    new TestNotifier(), events, new FixedSecureRandom());
            db.sync(() -> {
                engine.setNextDurationSeconds(20);
                return null;
            });

            assertThrows(ExecutionException.class, () -> db.sync(engine::advance));
            assertEquals("RESULTED", db.sync(() ->
                    repository.findSession(1).orElseThrow().state()));
            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, db.sync(engine::advance).status());
            var next = db.sync(repository::latestSession).orElseThrow();
            assertEquals(2, next.id());
            assertEquals(20_000, next.closesAt() - next.createdAt());
        } finally {
            db.close();
        }
    }

    @Test
    void voidCreditsOnceAndDebitsHouseBank(@TempDir java.nio.file.Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            EconomyManager economy = new EconomyManager(db);
            db.sync(() -> economy.addDirect("Jok", 1_000, "test.seed", "test:seed:jok", "test"));
            long now = 5_000_000L;
            seedOpenSession(repository, 1, now, 250, "Jok", "TAI");
            db.sync(() -> economy.addDirect("Jok", -250, "taixiu.bet",
                    "taixiu:bet:1:jok", "taixiu"));
            TestNotifier notifier = new TestNotifier();
            TaiXiuEngine engine = engine(repository, db, shortConfig(false),
                    new AtomicLong(now), notifier,
                    TaiXiuEventPublisher.DISABLED, new FixedSecureRandom());

            assertEquals(TaiXiuEngine.AdvanceStatus.VOIDED, db.sync(engine::voidCurrent).status());
            assertTrue(notifier.sounds.contains(TaiXiuNotifier.Sound.SESSION_VOIDED));
            assertEquals(1_000, economy.balanceSync("Jok"));
            assertEquals(10_000, db.sync(repository::bankBalance));
            assertEquals("REFUNDED", db.sync(() ->
                    repository.findBet(1, "Jok").orElseThrow().status()));

            db.sync(engine::voidCurrent);
            assertEquals(1_000, economy.balanceSync("Jok"));
            assertEquals(10_000, db.sync(repository::bankBalance));
        } finally {
            db.close();
        }
    }

    private static TaiXiuEngine engine(TaiXiuRepository repository, DatabaseManager db,
                                       TaiXiuConfig config, AtomicLong clock,
                                       TestNotifier notifier, TaiXiuEventPublisher events,
                                       SecureRandom random) {
        EconomyManager economy = new EconomyManager(db);
        PointLedger ledger = (name, amount, reason, key, actor) ->
                economy.addDirect(name, amount, reason, key, actor).ok();
        DisplayBus display = new DisplayBus();
        display.observe(notifier::recordDisplay);
        return new TaiXiuEngine(repository, ledger, () -> config, events, notifier,
                display, clock::get, random);
    }

    private static TaiXiuConfig shortConfig(boolean autoStart) {
        TaiXiuConfig config = new TaiXiuConfig();
        config.rules.taxPercent = 5; // cong legacy (Core TaxService thay o prod)
        config.session.durationSeconds = 10;
        config.session.lockBeforeEndSeconds = 1;
        config.session.autoStart = autoStart;
        config.session.emptyNoticeMinutes = 10;
        config.session.nextSessionDelaySeconds = 0;
        return config;
    }

    private static TaiXiuRepository readyRepository(DatabaseManager db) throws Exception {
        TaiXiuRepository repository = new TaiXiuRepository(db);
        repository.registerMigrations();
        assertEquals(1, repository.inTransaction(repository::moduleSchemaVersion));
        return repository;
    }

    private static void seedOpenSession(TaiXiuRepository repository, long sessionId, long now,
                                        long amount, String player, String side) throws Exception {
        repository.inTransaction(() -> {
            repository.initializeBankIfAbsent(10_000, "system", now);
            long id = repository.insertSession(new TaiXiuRepository.SessionDraft(
                    "OPEN", SEED, HASH, now, now + 10_000, now + 9_000));
            assertEquals(sessionId, id);
            repository.insertBet(new TaiXiuRepository.BetDraft(
                    id, player, side, amount, "ACTIVE", now));
            repository.adjustBank(amount, "BET", "session:" + id, player, now);
            return null;
        });
    }

    private static int scalarInt(DatabaseManager db, String sql) throws SQLException {
        try (var statement = db.connection().createStatement();
             var result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
        }
    }

    private static final class TestNotifier implements TaiXiuNotifier {
        private final List<String> messages = new ArrayList<>();
        private final List<BossbarUpdate> bossbarUpdates = new ArrayList<>();
        private final List<TaiXiuNotifier.Sound> sounds = new ArrayList<>();

        @Override
        public void broadcast(String message) {
            messages.add(message);
        }

        @Override
        public void send(String playerName, String message) {
        }

        @Override
        public void adminAlert(String message) {
            messages.add(message);
        }

        void recordDisplay(DisplayState state) {
            bossbarUpdates.add(new BossbarUpdate(state.sessionId(),
                    state.closesAtMs() - (long) state.durationSec() * 1_000L,
                    state.closesAtMs(), state.publishedAtMs(), state.taiStake(), state.xiuStake()));
        }

        @Override
        public void playSound(TaiXiuNotifier.Sound sound) {
            sounds.add(sound);
        }

        @Override
        public void playSoundTo(String playerName, TaiXiuNotifier.Sound sound) {
            sounds.add(sound);
        }
    }

    private record BossbarUpdate(long sessionId, long openedAt, long closesAt, long now,
                                 long taiStake, long xiuStake) {
    }

    private static final class TestEvents implements TaiXiuEventPublisher {
        private final Set<String> enabled;
        private final AtomicBoolean failSettledOnce;

        private TestEvents(Set<String> enabled, boolean failSettledOnce) {
            this.enabled = enabled;
            this.failSettledOnce = new AtomicBoolean(failSettledOnce);
        }

        @Override
        public boolean enabledFor(String event) {
            return enabled.contains(event);
        }

        @Override
        public String payload(String event, String eventId, TaiXiuRepository.SessionRecord session,
                              List<TaiXiuRepository.BetRecord> bets, long sentAt) {
            if ("session.settled".equals(event) && failSettledOnce.getAndSet(false)) {
                throw new IllegalStateException("simulated payload failure");
            }
            return "{\"eventId\":\"" + eventId + "\",\"seedHash\":\"" + session.seedHash() + "\"}";
        }
    }

    private static final class FixedSecureRandom extends SecureRandom {
        @Override
        public void nextBytes(byte[] bytes) {
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) i;
            }
        }
    }
}
