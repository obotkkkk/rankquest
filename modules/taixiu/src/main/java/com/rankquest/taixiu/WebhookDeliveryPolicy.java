package com.rankquest.taixiu;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;

public final class WebhookDeliveryPolicy {

    public enum Action {
        SENT,
        RETRY,
        DEFER,
        DEAD
    }

    public record Decision(Action action, int attempts, long nextAttemptAt,
                           long sentAt, String safeError) {
    }

    private WebhookDeliveryPolicy() {
    }

    public static Decision decide(TaiXiuRepository.OutboxRecord outbox,
                                  WebhookTransport.Result result, int maxAttempts,
                                  long now) {
        Objects.requireNonNull(outbox);
        Objects.requireNonNull(result);
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be positive");
        }
        if (result.type() == WebhookTransport.ResultType.DEFERRED) {
            return new Decision(Action.DEFER, outbox.attempts(),
                    Math.addExact(now, 60_000), 0, result.safeError());
        }
        if (result.type() == WebhookTransport.ResultType.CONFIG_ERROR) {
            return new Decision(Action.DEAD, outbox.attempts(), now, 0, result.safeError());
        }
        if (result.type() == WebhookTransport.ResultType.RESPONSE) {
            int status = result.statusCode();
            if (status >= 200 && status < 300) {
                return new Decision(Action.SENT, outbox.attempts(), now, now, null);
            }
            if (status == 429) {
                return new Decision(Action.DEFER, outbox.attempts(),
                        Math.addExact(now, retryAfterMillis(result.retryAfter(), now)),
                        0, "http_429");
            }
            if (status == 401 || status == 403 || status == 404) {
                return new Decision(Action.DEAD, outbox.attempts(), now, 0, "http_" + status);
            }
            if (status >= 300 && status < 400) {
                return new Decision(Action.DEAD, outbox.attempts(), now, 0, "redirect_blocked");
            }
            return retry(outbox, maxAttempts, now, "http_" + status);
        }
        return retry(outbox, maxAttempts, now,
                result.safeError() == null ? "network_error" : result.safeError());
    }

    public static long retryAfterMillis(String value, long now) {
        if (value != null) {
            try {
                long seconds = Long.parseLong(value.trim());
                return clampRetryAfter(Math.multiplyExact(seconds, 1_000));
            } catch (NumberFormatException | ArithmeticException ignored) {
                try {
                    long delay = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant().toEpochMilli() - now;
                    return clampRetryAfter(delay);
                } catch (DateTimeParseException | ArithmeticException ignoredDate) {
                    return 5_000;
                }
            }
        }
        return 5_000;
    }

    private static Decision retry(TaiXiuRepository.OutboxRecord outbox, int maxAttempts,
                                 long now, String safeError) {
        int attempts = Math.addExact(outbox.attempts(), 1);
        if (attempts >= maxAttempts) {
            return new Decision(Action.DEAD, attempts, now, 0, safeError);
        }
        return new Decision(Action.RETRY, attempts,
                Math.addExact(now, backoffMillis(attempts)), 0, safeError);
    }

    private static long backoffMillis(int attempts) {
        long delay = 5_000;
        for (int i = 1; i < attempts && delay < 3_600_000; i++) {
            delay = Math.min(3_600_000, delay * 3);
        }
        return delay;
    }

    private static long clampRetryAfter(long millis) {
        return Math.max(1_000, Math.min(300_000, millis));
    }
}
