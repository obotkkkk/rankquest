package com.rankquest.taixiu;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookTransportTest {

    @Test
    void resolvesAddressSignsBodyAndDoesNotFollowRedirects() throws Exception {
        AtomicInteger status = new AtomicInteger(200);
        AtomicInteger redirectHits = new AtomicInteger();
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/hook", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            signature.set(exchange.getRequestHeaders().getFirst("X-TaiXiu-Signature"));
            int currentStatus = status.get();
            if (currentStatus == 302) {
                exchange.getResponseHeaders().add("Location",
                        "http://127.0.0.1:" + server.getAddress().getPort() + "/redirect");
            }
            exchange.sendResponseHeaders(currentStatus, -1);
            exchange.close();
        });
        server.createContext("/redirect", exchange -> {
            redirectHits.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            WebhookConfig config = new WebhookConfig();
            config.enabled = true;
            config.allowPrivateNetwork = true;
            config.format = "json";
            config.secret = "unit-test-secret";
            config.url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
            WebhookTransport transport = new WebhookTransport(() -> config, new JdkHttpSender());
            TaiXiuRepository.OutboxRecord outbox =
                    outbox("{\"schema\":1,\"eventId\":\"fixed-id\"}");

            WebhookTransport.Result success = transport.send(outbox);

            assertEquals(200, success.statusCode());
            assertEquals(outbox.payload(), requestBody.get());
            assertEquals("sha256=" + hmac(config.secret, outbox.payload()), signature.get());
            assertEquals("fixed-id", outbox.eventId());

            status.set(302);
            WebhookTransport.Result redirect = transport.send(outbox);
            assertEquals(302, redirect.statusCode());
            assertEquals(0, redirectHits.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void blocksPrivateAddressesUnlessExplicitlyAllowed() {
        WebhookAddressPolicy.Check blocked = WebhookAddressPolicy.resolve(
                "http://169.254.169.254/latest/meta-data", false);
        WebhookAddressPolicy.Check blockedIpv6 = WebhookAddressPolicy.resolve(
                "http://[::1]:8080/hook", false);
        WebhookAddressPolicy.Check allowed = WebhookAddressPolicy.resolve(
                "http://127.0.0.1:8080/hook", true);

        assertFalse(blocked.allowed());
        assertEquals("private_address_blocked", blocked.errorCode());
        assertFalse(blockedIpv6.allowed());
        assertEquals("private_address_blocked", blockedIpv6.errorCode());
        assertTrue(allowed.allowed());
        assertNotNull(allowed.uri());
    }

    @Test
    void retryPolicyHonorsRetryAfterAndMarksRedirectsDead() {
        TaiXiuRepository.OutboxRecord row = outbox("{}");

        WebhookDeliveryPolicy.Decision retry = WebhookDeliveryPolicy.decide(row,
                new WebhookTransport.Result(WebhookTransport.ResultType.NETWORK_ERROR,
                        0, null, "network_error"), 8, 1_000);
        WebhookDeliveryPolicy.Decision rateLimited = WebhookDeliveryPolicy.decide(row,
                new WebhookTransport.Result(WebhookTransport.ResultType.RESPONSE,
                        429, "999", null), 8, 1_000);
        WebhookDeliveryPolicy.Decision redirect = WebhookDeliveryPolicy.decide(row,
                new WebhookTransport.Result(WebhookTransport.ResultType.RESPONSE,
                        302, null, null), 8, 1_000);

        assertEquals(WebhookDeliveryPolicy.Action.RETRY, retry.action());
        assertEquals(6_000, retry.nextAttemptAt());
        assertEquals(WebhookDeliveryPolicy.Action.DEFER, rateLimited.action());
        assertEquals(301_000, rateLimited.nextAttemptAt());
        assertEquals(0, rateLimited.attempts());
        assertEquals(WebhookDeliveryPolicy.Action.DEAD, redirect.action());
        assertEquals("redirect_blocked", redirect.safeError());
    }

    @Test
    void refusesPayloadOverLimitWithoutSending() {
        WebhookConfig config = new WebhookConfig();
        config.enabled = true;
        config.url = "https://127.0.0.1/hook";
        AtomicInteger sends = new AtomicInteger();
        WebhookTransport transport = new WebhookTransport(() -> config,
                (uri, body, headers, timeout) -> {
                    sends.incrementAndGet();
                    return new HttpSender.Response(204, Map.of());
                });

        WebhookTransport.Result result = transport.send(outbox(
                "x".repeat(WebhookPayloadBuilder.MAX_PAYLOAD_BYTES + 1)));

        assertEquals(WebhookTransport.ResultType.CONFIG_ERROR, result.type());
        assertEquals("payload_too_large", result.safeError());
        assertEquals(0, sends.get());
    }

    private static TaiXiuRepository.OutboxRecord outbox(String payload) {
        return new TaiXiuRepository.OutboxRecord(1, "fixed-id", "session.settled",
                7L, payload, 0, 0, 0, "PENDING", null, null);
    }

    private static String hmac(String secret, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
