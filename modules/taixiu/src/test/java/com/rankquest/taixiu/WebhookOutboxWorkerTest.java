package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WebhookOutboxWorkerTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    @Test
    void startupDeliveryMarksOutboxSentAndKeepsStableEventId(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        AtomicReference<String> receivedEventId = new AtomicReference<>();
        server.createContext("/hook", exchange -> {
            receivedEventId.set(exchange.getRequestHeaders().getFirst("X-TaiXiu-Event-Id"));
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        WebhookOutboxWorker worker = null;
        try {
            TaiXiuRepository repository = readyRepository(db);
            long now = System.currentTimeMillis();
            repository.inTransaction(() -> {
                long sessionId = repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, now, now + 60_000, now + 55_000));
                repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                        "stable-event-id", "session.settled", sessionId,
                        "{\"eventId\":\"stable-event-id\"}", now, now));
                return null;
            });
            WebhookConfig config = new WebhookConfig();
            config.enabled = true;
            config.allowPrivateNetwork = true;
            config.url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
            WebhookTransport transport = new WebhookTransport(() -> config, new JdkHttpSender());
            worker = new WebhookOutboxWorker(repository, transport, () -> config,
                    (name, task) -> db.async(name, task), System::currentTimeMillis,
                    (eventId, error) -> {
                    }, TaiXiuNotifier.NOOP);
            worker.start();

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            TaiXiuRepository.OutboxRecord delivered;
            do {
                delivered = db.sync(() -> repository.listOutbox(null, 10).getFirst());
                if ("SENT".equals(delivered.status())) {
                    break;
                }
                Thread.sleep(50);
            } while (System.nanoTime() < deadline);

            assertEquals("SENT", delivered.status());
            assertEquals("stable-event-id", delivered.eventId());
            assertEquals("stable-event-id", receivedEventId.get());
        } finally {
            if (worker != null) {
                worker.close();
            }
            server.stop(0);
            db.close();
        }
    }

    @Test
    void retriesPendingEventWithSameIdAfterBackoff(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        AtomicInteger requests = new AtomicInteger();
        Set<String> processedEventIds = ConcurrentHashMap.newKeySet();
        AtomicReference<String> firstEventId = new AtomicReference<>();
        AtomicReference<String> lastEventId = new AtomicReference<>();
        server.createContext("/hook", exchange -> {
            String eventId = exchange.getRequestHeaders().getFirst("X-TaiXiu-Event-Id");
            firstEventId.compareAndSet(null, eventId);
            lastEventId.set(eventId);
            processedEventIds.add(eventId);
            exchange.getRequestBody().readAllBytes();
            int currentRequest = requests.incrementAndGet();
            int status = switch (currentRequest) {
                case 1 -> 500;
                case 2 -> 429;
                default -> 204;
            };
            if (status == 429) {
                exchange.getResponseHeaders().add("Retry-After", "30");
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        WebhookOutboxWorker worker = null;
        try {
            TaiXiuRepository repository = readyRepository(db);
            long initialTime = 2_000_000L;
            AtomicReference<Long> clock = new AtomicReference<>(initialTime);
            repository.inTransaction(() -> {
                long sessionId = repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, initialTime, initialTime + 60_000,
                        initialTime + 55_000));
                repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                        "retry-stable-id", "session.settled", sessionId, "{}", initialTime,
                        initialTime));
                return null;
            });
            WebhookConfig config = new WebhookConfig();
            config.enabled = true;
            config.allowPrivateNetwork = true;
            config.url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
            WebhookTransport transport = new WebhookTransport(() -> config, new JdkHttpSender());
            worker = new WebhookOutboxWorker(repository, transport, () -> config,
                    (name, task) -> db.async(name, task), clock::get,
                    (eventId, error) -> {
                    }, TaiXiuNotifier.NOOP);
            worker.start();

            TaiXiuRepository.OutboxRecord retried = waitFor(db, repository,
                    row -> row.attempts() == 1, 8);
            assertEquals("PENDING", retried.status());
            assertEquals(initialTime + 5_000, retried.nextAttemptAt());
            clock.set(initialTime + 5_000);
            TaiXiuRepository.OutboxRecord rateLimited = waitFor(db, repository,
                    row -> requests.get() >= 2 && row.attempts() == 1
                            && row.nextAttemptAt() == initialTime + 35_000, 8);
            assertEquals("PENDING", rateLimited.status());
            clock.set(initialTime + 35_000);
            TaiXiuRepository.OutboxRecord delivered = waitFor(db, repository,
                    row -> "SENT".equals(row.status()), 8);

            assertEquals("SENT", delivered.status());
            assertEquals(3, requests.get());
            assertEquals("retry-stable-id", firstEventId.get());
            assertEquals(firstEventId.get(), lastEventId.get());
            assertEquals(1, processedEventIds.size());
        } finally {
            if (worker != null) {
                worker.close();
            }
            server.stop(0);
            db.close();
        }
    }

    @Test
    void opensCircuitAfterFiveConsecutiveFailures(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        TaiXiuRepository repository = readyRepository(db);
        AtomicInteger sends = new AtomicInteger();
        AtomicReference<Long> clock = new AtomicReference<>(10_000L);
        WebhookConfig config = new WebhookConfig();
        config.enabled = true;
        config.allowPrivateNetwork = true;
        config.url = "http://127.0.0.1:8080/hook";
        WebhookTransport transport = new WebhookTransport(() -> config, (uri, body, headers, timeout) -> {
            sends.incrementAndGet();
            return new HttpSender.Response(500, Map.of());
        });
        WebhookOutboxWorker worker = new WebhookOutboxWorker(repository, transport, () -> config,
                (name, task) -> {
                    throw new AssertionError("no DB dispatch expected");
                }, clock::get, (eventId, error) -> {
                }, TaiXiuNotifier.NOOP);
        try {
            for (int attempt = 0; attempt < 5; attempt++) {
                CountDownLatch completed = new CountDownLatch(1);
                worker.sendTest(testEvent(), result -> {
                    assertEquals(500, result.statusCode());
                    completed.countDown();
                });
                org.junit.jupiter.api.Assertions.assertTrue(
                        completed.await(3, TimeUnit.SECONDS));
                clock.updateAndGet(now -> now + 1_000);
            }

            CountDownLatch deferred = new CountDownLatch(1);
            AtomicReference<WebhookTransport.Result> blockedResult = new AtomicReference<>();
            worker.sendTest(testEvent(), result -> {
                blockedResult.set(result);
                deferred.countDown();
            });

            org.junit.jupiter.api.Assertions.assertTrue(deferred.await(3, TimeUnit.SECONDS));
            assertEquals(5, sends.get());
            assertEquals(WebhookTransport.ResultType.DEFERRED, blockedResult.get().type());
            assertEquals("circuit_open", blockedResult.get().safeError());
        } finally {
            worker.close();
            db.close();
        }
    }

    private static TaiXiuRepository.OutboxRecord testEvent() {
        return new TaiXiuRepository.OutboxRecord(0, "test-event-id", "test",
                null, "{}", 0, 0, 0, "PENDING", null, null);
    }

    private static TaiXiuRepository.OutboxRecord waitFor(DatabaseManager db,
                                                          TaiXiuRepository repository,
                                                          java.util.function.Predicate<TaiXiuRepository.OutboxRecord> condition,
                                                          int seconds) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        TaiXiuRepository.OutboxRecord row;
        do {
            row = db.sync(() -> repository.listOutbox(null, 10).getFirst());
            if (condition.test(row)) {
                return row;
            }
            Thread.sleep(50);
        } while (System.nanoTime() < deadline);
        return row;
    }

    private static TaiXiuRepository readyRepository(DatabaseManager db) throws Exception {
        TaiXiuRepository repository = new TaiXiuRepository(db);
        repository.registerMigrations();
        assertEquals(1, db.sync(repository::moduleSchemaVersion));
        return repository;
    }
}
