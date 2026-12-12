package com.rankquest.taixiu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookPayloadBuilderTest {

    private static final String SEED = "0123456789abcdef".repeat(4);
    private static final String SEED_HASH = "a".repeat(64);

    /**
     * Chay voi exposeSeed=true (hanh vi cu). Ghi chu: ten test noi "never reveal" nhung noi dung
     * lai khang dinh seedHash CO trong payload - giu nguyen ten va noi dung theo yeu cau.
     */
    @Test
    void automaticWebhookPayloadsNeverRevealTheSeed() {
        WebhookConfig config = enabledJsonConfig();
        config.events.add("opened");
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config, () -> true);
        TaiXiuRepository.SessionRecord opened = session("OPEN", null);

        JsonObject openedPayload = JsonParser.parseString(builder.payload(
                "session.opened", "opened-id", opened, List.of(), 10)).getAsJsonObject();

        assertEquals(SEED_HASH, openedPayload.getAsJsonObject("session")
                .get("seedHash").getAsString());
        assertTrue(openedPayload.getAsJsonObject("session").get("seedRevealed").isJsonNull());
        assertFalse(openedPayload.toString().contains(SEED));

        TaiXiuRepository.SessionRecord settled = session("SETTLED", SEED);
        JsonObject settledPayload = JsonParser.parseString(builder.payload(
                "session.settled", "settled-id", settled, List.of(), 11)).getAsJsonObject();

        assertFalse(settledPayload.getAsJsonObject("session").has("seedRevealed"));
        assertFalse(settledPayload.toString().contains(SEED));
    }

    @Test
    void discordPayloadDisablesMentionsAndOnlyIncludesOptedInWinners() {
        WebhookConfig config = enabledJsonConfig();
        config.format = "discord";
        config.includeWinners = true;
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);
        TaiXiuRepository.BetRecord winner = new TaiXiuRepository.BetRecord(
                7, "@everyone", "TAI", 100, "PAID", 190, 10, 1);
        String payload = builder.payload("session.settled", "event-id",
                session("SETTLED", SEED), List.of(winner), 10);
        JsonObject root = JsonParser.parseString(payload).getAsJsonObject();

        assertEquals(0, root.getAsJsonObject("allowed_mentions")
                .getAsJsonArray("parse").size());
        assertTrue(payload.contains("＠everyone"));
        assertFalse(payload.contains("eventId"));
        assertFalse(payload.contains(SEED));
        assertFalse(payload.contains("Seed đã công bố"));
    }

    @Test
    void rejectsUnsettledRevealAndOversizedPayload() {
        WebhookConfig config = enabledJsonConfig();
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);

        assertThrows(IllegalArgumentException.class, () -> builder.payload(
                "session.settled", "event-id", session("RESULTED", null), List.of(), 10));
        assertThrows(IllegalArgumentException.class, () -> WebhookPayloadBuilder.checkedSize(
                "x".repeat(WebhookPayloadBuilder.MAX_PAYLOAD_BYTES + 1)));
    }

    private static WebhookConfig enabledJsonConfig() {
        WebhookConfig config = new WebhookConfig();
        config.enabled = true;
        config.url = "https://hooks.example.test/webhook";
        config.format = "json";
        return config;
    }

    private static TaiXiuRepository.SessionRecord session(String state, String revealedSeed) {
        return new TaiXiuRepository.SessionRecord(7, state, SEED, SEED_HASH,
                revealedSeed, 3, 2, 2, 7, "XIU", false,
                1, 2, 3, 4L, "SETTLED".equals(state) ? 5L : null);
    }
}
