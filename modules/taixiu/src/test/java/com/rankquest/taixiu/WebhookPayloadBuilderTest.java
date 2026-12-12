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

    @Test
    void payloadKetThucLietKeAiDatBenNaoVaLaiLo() {
        WebhookConfig config = enabledJsonConfig();
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);
        TaiXiuRepository.BetRecord winner = new TaiXiuRepository.BetRecord(
                7, "Mia", "XIU", 100, "PAID", 190, 10, 1);
        TaiXiuRepository.BetRecord loser = new TaiXiuRepository.BetRecord(
                7, "Jok", "TAI", 250, "LOST", 0, 0, 1);
        TaiXiuRepository.BetRecord refunded = new TaiXiuRepository.BetRecord(
                7, "Sam", "TAI", 50, "REFUNDED", 0, 0, 1);

        JsonObject payload = JsonParser.parseString(builder.payload("session.settled",
                "event-id", session("SETTLED", SEED),
                List.of(winner, loser, refunded), 10)).getAsJsonObject();
        JsonObject session = payload.getAsJsonObject("session");

        assertEquals(3, session.get("betCount").getAsInt());
        assertEquals(3, session.get("betsShown").getAsInt());
        var bets = session.getAsJsonArray("bets");
        assertEquals("Jok", bets.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("TAI", bets.get(0).getAsJsonObject().get("side").getAsString());
        assertEquals(250, bets.get(0).getAsJsonObject().get("stake").getAsLong());
        assertEquals("LOSE", bets.get(0).getAsJsonObject().get("result").getAsString());
        assertEquals(-250, bets.get(0).getAsJsonObject().get("profit").getAsLong());

        assertEquals("Mia", bets.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals("XIU", bets.get(1).getAsJsonObject().get("side").getAsString());
        assertEquals("WIN", bets.get(1).getAsJsonObject().get("result").getAsString());
        assertEquals(190, bets.get(1).getAsJsonObject().get("payout").getAsLong());
        assertEquals(90, bets.get(1).getAsJsonObject().get("profit").getAsLong());

        assertEquals("REFUND", bets.get(2).getAsJsonObject().get("result").getAsString());
        assertEquals(0, bets.get(2).getAsJsonObject().get("profit").getAsLong());
        assertFalse(payload.toString().contains(SEED));
    }

    @Test
    void chiTietDatCuocCoTheTat() {
        WebhookConfig config = enabledJsonConfig();
        config.includeBetDetails = false;
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);

        JsonObject session = JsonParser.parseString(builder.payload("session.settled",
                        "event-id", session("SETTLED", SEED), List.of(), 10))
                .getAsJsonObject().getAsJsonObject("session");

        assertFalse(session.has("bets"));
        assertFalse(session.has("betCount"));
    }

    @Test
    void chiTietDatCuocVanDuoiGioiHanPayload() {
        WebhookConfig config = enabledJsonConfig();
        List<TaiXiuRepository.BetRecord> bets = new java.util.ArrayList<>();
        for (int i = 0; i < 500; i++) {
            bets.add(new TaiXiuRepository.BetRecord(7, "player" + i + "abcdefgh", "TAI",
                    1_000_000L + i, "PAID", 1_900_000L + i, 5, 1));
        }
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);

        String payload = builder.payload("session.settled", "event-id",
                session("SETTLED", SEED), bets, 10);

        assertTrue(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                <= WebhookPayloadBuilder.MAX_PAYLOAD_BYTES);
        JsonObject session = JsonParser.parseString(payload).getAsJsonObject();
        assertEquals(500, session.getAsJsonObject("session").get("betCount").getAsInt());
        assertEquals(50, session.getAsJsonObject("session").get("betsShown").getAsInt());
    }

    @Test
    void discordCoDanhSachDatCuocVaLaiLo() {
        WebhookConfig config = enabledJsonConfig();
        config.format = "discord";
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);
        TaiXiuRepository.BetRecord winner = new TaiXiuRepository.BetRecord(
                7, "Mia", "XIU", 100, "PAID", 190, 10, 1);
        TaiXiuRepository.BetRecord loser = new TaiXiuRepository.BetRecord(
                7, "Jok", "TAI", 250, "LOST", 0, 0, 1);

        String payload = builder.payload("session.settled", "event-id",
                session("SETTLED", SEED), List.of(winner, loser), 10);

        assertTrue(payload.contains("Đặt cược"), payload);
        assertTrue(payload.contains("Jok: TÀI 250 → -250"), payload);
        assertTrue(payload.contains("Mia: XỈU 100 → +90"), payload);
        assertFalse(payload.contains(SEED));
    }

    @Test
    void payloadPhienBiHuyGhiRefund() {
        WebhookConfig config = enabledJsonConfig();
        WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> config);
        TaiXiuRepository.BetRecord refunded = new TaiXiuRepository.BetRecord(
                7, "Sam", "XIU", 50, "REFUNDED", 0, 0, 1);

        JsonObject session = JsonParser.parseString(builder.payload("session.voided",
                        "event-id", session("VOID", null), List.of(refunded), 10))
                .getAsJsonObject().getAsJsonObject("session");

        assertEquals("REFUND", session.getAsJsonArray("bets")
                .get(0).getAsJsonObject().get("result").getAsString());
        assertEquals(0, session.getAsJsonArray("bets")
                .get(0).getAsJsonObject().get("profit").getAsLong());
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
