package com.rankquest.taixiu;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

public final class WebhookOutboxWorker implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private final TaiXiuRepository repository;
    private final WebhookTransport transport;
    private final Supplier<WebhookConfig> configSupplier;
    private final DatabaseDispatcher database;
    private final LongSupplier clock;
    private final BiConsumer<String, String> deadAudit;
    private final TaiXiuNotifier notifier;
    private final ScheduledExecutorService poller;
    private final ExecutorService sender;
    private final AtomicBoolean batchInFlight = new AtomicBoolean();
    private final AtomicBoolean authorizationAlertSent = new AtomicBoolean();
    private volatile boolean closed;
    private long nextRequestAt;
    private long circuitOpenUntil;
    private int consecutiveFailures;

    public WebhookOutboxWorker(TaiXiuRepository repository, WebhookTransport transport,
                               Supplier<WebhookConfig> configSupplier,
                               DatabaseDispatcher database, LongSupplier clock,
                               BiConsumer<String, String> deadAudit,
                               TaiXiuNotifier notifier) {
        this.repository = Objects.requireNonNull(repository);
        this.transport = Objects.requireNonNull(transport);
        this.configSupplier = Objects.requireNonNull(configSupplier);
        this.database = Objects.requireNonNull(database);
        this.clock = Objects.requireNonNull(clock);
        this.deadAudit = Objects.requireNonNull(deadAudit);
        this.notifier = Objects.requireNonNull(notifier);
        this.poller = Executors.newSingleThreadScheduledExecutor(
                task -> daemonThread(task, "taixiu-webhook-poll"));
        this.sender = Executors.newSingleThreadExecutor(
                task -> daemonThread(task, "taixiu-webhook"));
    }

    public void start() {
        if (closed) {
            throw new IllegalStateException("Webhook outbox worker is closed");
        }
        poller.scheduleWithFixedDelay(this::poll, 0, 2, TimeUnit.SECONDS);
    }

    public void sendTest(TaiXiuRepository.OutboxRecord testEvent,
                         Consumer<WebhookTransport.Result> completion) {
        Objects.requireNonNull(testEvent);
        Objects.requireNonNull(completion);
        sender.execute(() -> {
            long now = clock.getAsLong();
            if (closed || circuitOpenUntil > now) {
                completion.accept(new WebhookTransport.Result(
                        WebhookTransport.ResultType.DEFERRED, 0, null,
                        closed ? "worker_stopped" : "circuit_open"));
                return;
            }
            if (now < nextRequestAt && !sleep(nextRequestAt - now)) {
                completion.accept(new WebhookTransport.Result(
                        WebhookTransport.ResultType.DEFERRED, 0, null, "interrupted"));
                return;
            }
            WebhookTransport.Result result = transport.send(testEvent);
            long completedAt = clock.getAsLong();
            updateCircuit(result, completedAt);
            nextRequestAt = completedAt + 1_000;
            completion.accept(result);
        });
    }

    public void resetAuthorizationAlert() {
        authorizationAlertSent.set(false);
    }

    private void poll() {
        if (closed || !batchInFlight.compareAndSet(false, true)) {
            return;
        }
        WebhookConfig config = configSupplier.get();
        if (!config.enabled) {
            batchInFlight.set(false);
            return;
        }
        database.async("taixiu.webhook.poll", () -> {
            try {
                long now = clock.getAsLong();
                if (config.validate() != null) {
                    deferPendingRows(now, "invalid_webhook_config");
                    batchInFlight.set(false);
                    return;
                }
                long retentionMillis = TimeUnit.DAYS.toMillis(config.retentionDays);
                repository.cleanupSentOutbox(now - retentionMillis);
                int overflow = repository.failOldestPendingOutbox(config.maxPending);
                if (overflow > 0) {
                    LOGGER.warn("[RankQuest] Tai Xiu webhook pending limit reached; {} old events marked DEAD",
                            overflow);
                }
                List<TaiXiuRepository.OutboxRecord> rows = repository.pendingOutbox(now, 10);
                if (rows.isEmpty()) {
                    batchInFlight.set(false);
                    return;
                }
                sender.execute(() -> deliver(rows));
            } catch (SQLException | RejectedExecutionException | IllegalArgumentException e) {
                LOGGER.error("[RankQuest] Tai Xiu webhook outbox poll failed");
                batchInFlight.set(false);
            } catch (ArithmeticException e) {
                LOGGER.error("[RankQuest] Tai Xiu webhook retention configuration overflow");
                batchInFlight.set(false);
            }
        });
    }

    private void deliver(List<TaiXiuRepository.OutboxRecord> rows) {
        try {
            for (TaiXiuRepository.OutboxRecord row : rows) {
                if (closed || Thread.currentThread().isInterrupted()) {
                    break;
                }
                long now = clock.getAsLong();
                if (circuitOpenUntil > now) {
                    saveDecision(row, new WebhookDeliveryPolicy.Decision(
                            WebhookDeliveryPolicy.Action.DEFER, row.attempts(),
                            circuitOpenUntil, 0, "circuit_open"));
                    continue;
                }
                if (now < nextRequestAt && !sleep(nextRequestAt - now)) {
                    break;
                }
                WebhookTransport.Result result = transport.send(row);
                long completedAt = clock.getAsLong();
                updateCircuit(result, completedAt);
                nextRequestAt = completedAt + 1_000;
                int maxAttempts = configSupplier.get().maxAttempts;
                if (maxAttempts < 1 || maxAttempts > 20) {
                    maxAttempts = 1;
                }
                WebhookDeliveryPolicy.Decision decision = WebhookDeliveryPolicy.decide(
                        row, result, maxAttempts, completedAt);
                saveDecision(row, decision);
            }
        } finally {
            batchInFlight.set(false);
        }
    }

    private void updateCircuit(WebhookTransport.Result result, long now) {
        if (result.type() == WebhookTransport.ResultType.RESPONSE
                && result.statusCode() >= 200 && result.statusCode() < 300) {
            consecutiveFailures = 0;
            circuitOpenUntil = 0;
            return;
        }
        if (result.type() == WebhookTransport.ResultType.RESPONSE
                && result.statusCode() == 429) {
            return;
        }
        if (result.type() == WebhookTransport.ResultType.DEFERRED) {
            return;
        }
        if (++consecutiveFailures >= 5) {
            circuitOpenUntil = now + 60_000;
            consecutiveFailures = 0;
            LOGGER.warn("[RankQuest] Tai Xiu webhook circuit opened for 60 seconds");
        }
    }

    private void saveDecision(TaiXiuRepository.OutboxRecord row,
                             WebhookDeliveryPolicy.Decision decision) {
        database.async("taixiu.webhook.delivery-result", () -> {
            try {
                boolean updated = switch (decision.action()) {
                    case SENT -> repository.markOutboxSent(row.id(), decision.sentAt());
                    case RETRY -> repository.retryOutbox(row.id(), decision.attempts(),
                            decision.nextAttemptAt(), decision.safeError());
                    case DEFER -> repository.deferOutbox(row.id(), decision.nextAttemptAt(),
                            decision.safeError());
                    case DEAD -> repository.markOutboxDead(row.id(), decision.attempts(),
                            decision.safeError());
                };
                if (updated && decision.action() == WebhookDeliveryPolicy.Action.DEAD) {
                    deadAudit.accept(row.eventId(), decision.safeError());
                    if (isAuthorizationFailure(decision.safeError())
                            && authorizationAlertSent.compareAndSet(false, true)) {
                        notifier.adminAlert(TaiXiuMessages.PREFIX
                                + "§cWebhook bị từ chối (401/403/404); kiểm tra cấu hình webhook.json.");
                    }
                    LOGGER.warn("[RankQuest] Tai Xiu webhook event marked DEAD ({})",
                            decision.safeError());
                } else if (updated && decision.action() == WebhookDeliveryPolicy.Action.RETRY) {
                    LOGGER.warn("[RankQuest] Tai Xiu webhook delivery scheduled for retry ({})",
                            decision.safeError());
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] Tai Xiu webhook result could not be saved");
            }
        });
    }

    private void deferPendingRows(long now, String error) throws SQLException {
        for (TaiXiuRepository.OutboxRecord row : repository.pendingOutbox(now, 10)) {
            repository.deferOutbox(row.id(), now + 60_000, error);
        }
    }

    private boolean sleep(long millis) {
        try {
            Thread.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean isAuthorizationFailure(String error) {
        return "http_401".equals(error) || "http_403".equals(error) || "http_404".equals(error);
    }

    private static Thread daemonThread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        return thread;
    }

    @Override
    public void close() {
        closed = true;
        poller.shutdownNow();
        sender.shutdown();
        try {
            if (!sender.awaitTermination(2, TimeUnit.SECONDS)) {
                sender.shutdownNow();
            }
        } catch (InterruptedException e) {
            sender.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
