package com.rankquest.taixiu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

public final class WebhookTransport {

    public enum ResultType {
        RESPONSE,
        NETWORK_ERROR,
        CONFIG_ERROR,
        DEFERRED
    }

    public record Result(ResultType type, int statusCode, String retryAfter, String safeError) {
    }

    private final Supplier<WebhookConfig> configSupplier;
    private final HttpSender sender;

    public WebhookTransport(Supplier<WebhookConfig> configSupplier, HttpSender sender) {
        this.configSupplier = Objects.requireNonNull(configSupplier);
        this.sender = Objects.requireNonNull(sender);
    }

    public Result send(TaiXiuRepository.OutboxRecord outbox) {
        WebhookConfig config = Objects.requireNonNull(configSupplier.get());
        String validationError = config.validate();
        if (validationError != null) {
            return new Result(ResultType.CONFIG_ERROR, 0, null, "invalid_webhook_config");
        }
        if (!config.enabled) {
            return new Result(ResultType.DEFERRED, 0, null, "webhook_disabled");
        }
        byte[] body = outbox.payload().getBytes(StandardCharsets.UTF_8);
        if (body.length > WebhookPayloadBuilder.MAX_PAYLOAD_BYTES) {
            return new Result(ResultType.CONFIG_ERROR, 0, null, "payload_too_large");
        }

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("X-TaiXiu-Event-Id", outbox.eventId());
        headers.put("X-TaiXiu-Schema", "1");
        boolean jsonSchema;
        try {
            JsonElement parsed = JsonParser.parseString(new String(body, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return new Result(ResultType.CONFIG_ERROR, 0, null, "invalid_payload");
            }
            JsonObject payload = parsed.getAsJsonObject();
            jsonSchema = payload.has("schema") && payload.get("schema").getAsInt() == 1;
        } catch (JsonParseException | IllegalStateException | NumberFormatException e) {
            return new Result(ResultType.CONFIG_ERROR, 0, null, "invalid_payload");
        }
        if (jsonSchema && !config.secret.isEmpty()) {
            try {
                headers.put("X-TaiXiu-Signature", "sha256=" + sign(config.secret, body));
            } catch (GeneralSecurityException e) {
                return new Result(ResultType.CONFIG_ERROR, 0, null, "signature_unavailable");
            }
        }

        try {
            WebhookAddressPolicy.Check address = WebhookAddressPolicy.resolve(
                    config.url, config.allowPrivateNetwork);
            if (!address.allowed()) {
                return new Result(ResultType.CONFIG_ERROR, 0, null, address.errorCode());
            }
            HttpSender.Response response = sender.post(address.uri(), body, Map.copyOf(headers),
                    Duration.ofSeconds(config.timeoutSeconds));
            return new Result(ResultType.RESPONSE, response.statusCode(),
                    response.header("Retry-After"), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(ResultType.NETWORK_ERROR, 0, null, "interrupted");
        } catch (java.io.IOException e) {
            return new Result(ResultType.NETWORK_ERROR, 0, null, "network_error");
        } catch (IllegalArgumentException e) {
            return new Result(ResultType.CONFIG_ERROR, 0, null, "request_invalid");
        } catch (SecurityException e) {
            return new Result(ResultType.NETWORK_ERROR, 0, null, "network_denied");
        }
    }

    private static String sign(String secret, byte[] body) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }
}
