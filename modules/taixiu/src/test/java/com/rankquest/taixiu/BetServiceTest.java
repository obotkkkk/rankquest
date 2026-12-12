package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BetServiceTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    @Test
    void acceptsOnceAndAppliesCooldownDuplicateAndPoolLimits(@TempDir Path dir) throws Exception {
        Fixture fixture = new Fixture(dir, 10_000);
        try {
            fixture.seedPlayer("Jok", 1_000);
            fixture.seedPlayer("Mia", 1_000);
            BetService service = fixture.service(new TaiXiuConfig());

            BetService.Result accepted = fixture.db.sync(() -> service.bet("Jok", "TAI", 100));
            assertEquals(BetService.Status.ACCEPTED, accepted.status());
            assertEquals(900, fixture.economy.balanceSync("Jok"));
            assertEquals(10_100, fixture.db.sync(fixture.repository::bankBalance));
            assertEquals("ACTIVE", fixture.db.sync(() ->
                    fixture.repository.findBet(1, "Jok").orElseThrow().status()));
            assertEquals(100, fixture.notifier.bossbarUpdates.getLast().taiStake());
            assertEquals(0, fixture.notifier.bossbarUpdates.getLast().xiuStake());
            assertEquals(fixture.clock.get(), fixture.notifier.bossbarUpdates.getLast().now());
            assertEquals(TaiXiuNotifier.Sound.BET_ACCEPTED, fixture.notifier.sounds.getLast());

            assertEquals(BetService.Status.COOLDOWN,
                    fixture.db.sync(() -> service.bet("Jok", "XIU", 100)).status());
            fixture.clock.addAndGet(1_001);
            assertEquals(BetService.Status.DUPLICATE,
                    fixture.db.sync(() -> service.bet("Jok", "XIU", 100)).status());

            fixture.config.bet.maxSessionPool = 100;
            fixture.clock.addAndGet(1_001);
            assertEquals(BetService.Status.POOL_LIMIT,
                    fixture.db.sync(() -> service.bet("Mia", "XIU", 100)).status());
            assertEquals(1_000, fixture.economy.balanceSync("Mia"));
        } finally {
            fixture.close();
        }
    }

    @Test
    void rejectsInsufficientFundsBotsDailyLossAndHouseExposure(@TempDir Path dir) throws Exception {
        Fixture fixture = new Fixture(dir, 150);
        try {
            fixture.seedPlayer("Poor", 50);
            fixture.seedPlayer("Bot", 1_000);
            fixture.seedPlayer("Jok", 1_000);
            BetService service = fixture.service(new TaiXiuConfig());

            assertEquals(BetService.Status.INSUFFICIENT_POINTS,
                    fixture.db.sync(() -> service.bet("Poor", "TAI", 100)).status());
            assertEquals(BetService.Status.PERMISSION_DENIED,
                    fixture.db.sync(() -> service.bet("Bot", "TAI", 100)).status());
            assertEquals(50, fixture.economy.balanceSync("Poor"));

            assertEquals(BetService.Status.ACCEPTED,
                    fixture.db.sync(() -> service.bet("Jok", "TAI", 100)).status());
            fixture.seedPlayer("Mia", 1_000);
            fixture.clock.addAndGet(1_001);
            assertEquals(BetService.Status.EXPOSURE_LIMIT,
                    fixture.db.sync(() -> service.bet("Mia", "TAI", 100)).status());
            assertEquals(1_000, fixture.economy.balanceSync("Mia"));

            fixture.config.limits.dailyLossLimit = 50;
            fixture.seedPlayer("Sam", 1_000);
            fixture.clock.addAndGet(1_001);
            assertEquals(BetService.Status.DAILY_LIMIT,
                    fixture.db.sync(() -> service.bet("Sam", "XIU", 100)).status());
            assertEquals(1_000, fixture.economy.balanceSync("Sam"));
        } finally {
            fixture.close();
        }
    }

    @Test
    void rejectsAfterLockAndWhenBankIsClosed(@TempDir Path dir) throws Exception {
        Fixture fixture = new Fixture(dir, 10_000);
        try {
            fixture.seedPlayer("Jok", 1_000);
            BetService service = fixture.service(new TaiXiuConfig());

            fixture.clock.set(1_009_000);
            assertEquals(BetService.Status.LOCKED,
                    fixture.db.sync(() -> service.bet("Jok", "TAI", 100)).status());
            fixture.clock.set(1_000_000);
            fixture.repository.inTransaction(() -> {
                fixture.repository.adjustBank(-9_999, "TEST", "close", "test",
                        fixture.clock.get());
                return null;
            });
            assertEquals(BetService.Status.BANK_CLOSED,
                    fixture.db.sync(() -> service.bet("Jok", "TAI", 100)).status());
        } finally {
            fixture.close();
        }
    }

    @Test
    void dailyLossIncludesSettledLosses(@TempDir Path dir) throws Exception {
        Fixture fixture = new Fixture(dir, 10_000);
        try {
            fixture.seedPlayer("Sam", 1_000);
            fixture.repository.inTransaction(() -> {
                fixture.repository.insertBet(new TaiXiuRepository.BetDraft(
                        1, "Previous", "TAI", 100, "ACTIVE", fixture.clock.get()));
                fixture.repository.adjustBank(100, "BET", "previous", "Previous",
                        fixture.clock.get());
                fixture.repository.recordSessionResult(1,
                        ProvablyFair.fromDice(3, 2, 2), false, fixture.clock.get());
                fixture.repository.resolveActiveBet(1, "Previous", false, 0, 0);
                fixture.repository.settleSession(1, fixture.clock.get());
                fixture.repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, fixture.clock.get(),
                        fixture.clock.get() + 10_000, fixture.clock.get() + 9_000));
                return null;
            });
            fixture.config.limits.dailyLossLimit = 150;
            BetService service = fixture.service(new TaiXiuConfig());

            assertEquals(BetService.Status.DAILY_LIMIT,
                    fixture.db.sync(() -> service.bet("Sam", "XIU", 100)).status());
            assertEquals(1_000, fixture.economy.balanceSync("Sam"));
        } finally {
            fixture.close();
        }
    }

    @Test
    void unresolvedPendingBetBlocksNewBetsAcrossSessions(@TempDir Path dir) throws Exception {
        Fixture fixture = new Fixture(dir, 10_000);
        try {
            fixture.seedPlayer("Sam", 1_000);
            fixture.repository.inTransaction(() -> {
                fixture.repository.insertBet(new TaiXiuRepository.BetDraft(
                        1, "Previous", "TAI", 100, "PENDING", fixture.clock.get()));
                return null;
            });
            BetService service = fixture.service(new TaiXiuConfig());

            assertEquals(BetService.Status.RECOVERY_PENDING,
                    fixture.db.sync(() -> service.bet("Sam", "XIU", 100)).status());
            assertEquals(1_000, fixture.economy.balanceSync("Sam"));
        } finally {
            fixture.close();
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final DatabaseManager db;
        private final TaiXiuRepository repository;
        private final EconomyManager economy;
        private final TaiXiuConfig config = new TaiXiuConfig();
        private final AtomicLong clock = new AtomicLong(1_000_000);
        private final TestNotifier notifier = new TestNotifier();

        private Fixture(Path dir, long initialBank) throws Exception {
            db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            economy = new EconomyManager(db);
            config.bet.min = 100;
            config.bet.max = 1_000;
            config.bet.maxSessionPool = 1_000;
            config.bet.attemptCooldownMs = 1_000;
            config.bank.minOpenBalance = 100;
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(initialBank, "system", clock.get());
                repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, clock.get(), clock.get() + 10_000,
                        clock.get() + 9_000));
                return null;
            });
        }

        private void seedPlayer(String name, int balance) throws Exception {
            db.sync(() -> economy.addDirect(name, balance, "test.seed",
                    "test:seed:" + name.toLowerCase(), "test"));
        }

        private BetService service(TaiXiuConfig config) {
            config.bet = this.config.bet;
            config.bank = this.config.bank;
            config.limits = this.config.limits;
            return new BetService(repository,
                    (name, amount, reason, key, actor) ->
                            economy.addDirect(name, amount, reason, key, actor).ok(),
                    () -> config, name -> !"Bot".equalsIgnoreCase(name),
                    notifier, clock::get, (name, detail) -> {
                    });
        }

        @Override
        public void close() {
            db.close();
        }
    }

    private static final class TestNotifier implements TaiXiuNotifier {
        private final List<BossbarUpdate> bossbarUpdates = new ArrayList<>();
        private final List<Sound> sounds = new ArrayList<>();

        @Override
        public void broadcast(String message) {
        }

        @Override
        public void send(String playerName, String message) {
        }

        @Override
        public void adminAlert(String message) {
        }

        @Override
        public void updateBossbar(long sessionId, long openedAt, long closesAt, long now,
                                  long taiStake, long xiuStake) {
            bossbarUpdates.add(new BossbarUpdate(now, taiStake, xiuStake));
        }

        @Override
        public void playSoundTo(String playerName, Sound sound) {
            sounds.add(sound);
        }

        @Override
        public void clearBossbar() {
        }
    }

    private record BossbarUpdate(long now, long taiStake, long xiuStake) {
    }
}
