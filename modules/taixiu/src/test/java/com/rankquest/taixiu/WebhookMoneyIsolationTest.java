package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WebhookMoneyIsolationTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    @Test
    void failedWebhookDeliveryDoesNotChangeSettledMoneyOrSession(@TempDir Path dir)
            throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        WebhookOutboxWorker worker = null;
        try {
            TaiXiuRepository repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            EconomyManager economy = new EconomyManager(db);
            db.sync(() -> economy.addDirect("Jok", 1_000, "test.seed", "test:seed:jok", "test"));
            long now = 3_000_000L;
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(10_000, "system", now);
                repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, now, now + 10_000, now + 9_000));
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        1, "Jok", "XIU", 100, "ACTIVE", now));
                repository.adjustBank(100, "BET", "session:1", "Jok", now);
                return null;
            });
            db.sync(() -> economy.addDirect("Jok", -100, "taixiu.bet",
                    "taixiu:bet:1:jok", "taixiu"));

            WebhookConfig webhookConfig = new WebhookConfig();
            webhookConfig.enabled = true;
            webhookConfig.format = "json";
            webhookConfig.allowPrivateNetwork = true;
            webhookConfig.url = "http://127.0.0.1:8080/hook";
            WebhookPayloadBuilder payloads = new WebhookPayloadBuilder(() -> webhookConfig);
            TaiXiuConfig gameConfig = new TaiXiuConfig();
            gameConfig.rules.taxPercent = 5; // cong legacy
            gameConfig.session.autoStart = false;
            gameConfig.session.durationSeconds = 10;
            gameConfig.session.lockBeforeEndSeconds = 1;
            AtomicLong clock = new AtomicLong(now + 10_000);
            TaiXiuEngine engine = new TaiXiuEngine(repository,
                    (name, amount, reason, key, actor) ->
                            economy.addDirect(name, amount, reason, key, actor).ok(),
                    () -> gameConfig, payloads, TaiXiuNotifier.NOOP, new DisplayBus(),
                    clock::get, new FixedSecureRandom());

            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, db.sync(engine::advance).status());
            assertEquals(1_095, economy.balanceSync("Jok"));
            assertEquals(9_905, db.sync(repository::bankBalance));
            assertEquals("SETTLED", db.sync(() ->
                    repository.findSession(1).orElseThrow().state()));

            WebhookTransport transport = new WebhookTransport(() -> webhookConfig,
                    (uri, body, headers, timeout) -> new HttpSender.Response(500, java.util.Map.of()));
            worker = new WebhookOutboxWorker(repository, transport, () -> webhookConfig,
                    (name, task) -> db.async(name, task), clock::get,
                    (eventId, error) -> {
                    }, TaiXiuNotifier.NOOP);
            worker.start();
            TaiXiuRepository.OutboxRecord row = waitForAttempt(db, repository);

            assertEquals("PENDING", row.status());
            assertEquals(1, row.attempts());
            assertEquals(1_095, economy.balanceSync("Jok"));
            assertEquals(9_905, db.sync(repository::bankBalance));
            assertEquals(TaiXiuEngine.AdvanceStatus.DISABLED, db.sync(engine::advance).status());
            assertEquals("SETTLED", db.sync(() ->
                    repository.findSession(1).orElseThrow().state()));
        } finally {
            if (worker != null) {
                worker.close();
            }
            db.close();
        }
    }

    private static TaiXiuRepository.OutboxRecord waitForAttempt(DatabaseManager db,
                                                                 TaiXiuRepository repository)
            throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        TaiXiuRepository.OutboxRecord row;
        do {
            row = db.sync(() -> repository.listOutbox(null, 10).getFirst());
            if (row.attempts() == 1) {
                return row;
            }
            Thread.sleep(50);
        } while (System.nanoTime() < deadline);
        return row;
    }

    private static final class FixedSecureRandom extends java.security.SecureRandom {
        @Override
        public void nextBytes(byte[] bytes) {
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) i;
            }
        }
    }
}
