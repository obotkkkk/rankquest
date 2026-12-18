package com.rankquest.taixiu;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ket qua duoc chot ngay khi mo phien va day webhook "session.predetermined"
 * (tuy chon, mac dinh TAT vi payload tiet lo ket qua truoc khi dong cuoc).
 */
class PredeterminedResultTest {

    @Test
    void macDinhKhongGuiSuKienChotKetQua(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, false, "opened", "settled");
        try {
            rig.advance();
            assertEquals(0, rig.countPredetermined());
        } finally {
            rig.close();
        }
    }

    @Test
    void chotKetQuaKhiMoPhienVaGuiWebhook(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, false, "predetermined", "settled");
        try {
            rig.advance();
            assertEquals(1, rig.countPredetermined());

            JsonObject payload = rig.predeterminedPayload();
            JsonObject session = payload.getAsJsonObject("session");
            assertEquals("session.predetermined", payload.get("event").getAsString());
            assertEquals(1, session.get("id").getAsLong());
            assertEquals("XIU", session.get("outcome").getAsString());
            assertEquals(7, session.get("total").getAsInt());
            assertEquals(3, session.getAsJsonArray("dice").get(0).getAsInt());
            assertEquals(2, session.getAsJsonArray("dice").get(1).getAsInt());
            assertEquals(2, session.getAsJsonArray("dice").get(2).getAsInt());
            assertFalse(session.has("seedHash"), "exposeSeed=false thi khong co seedHash");
            assertFalse(session.has("seedRevealed"));
            assertFalse(payload.toString().contains(rig.seed()));

            // ket qua cuoi phien phai dung bang ket qua da chot luc mo phien
            rig.placeBetAndSettle();
            TaiXiuRepository.SessionRecord settled =
                    rig.db.sync(() -> rig.repository.findSession(1L)).orElseThrow();
            assertEquals("SETTLED", settled.state());
            assertEquals(3, settled.dice1());
            assertEquals(2, settled.dice2());
            assertEquals(2, settled.dice3());
            assertEquals("XIU", settled.result());
        } finally {
            rig.close();
        }
    }

    @Test
    void ketQuaDaChotKhongDoiKhiConfigDoiGiuaPhien(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, false, "predetermined");
        try {
            // tim mot seed cho ra tong 3/18 (SPECIAL) khi disableSpecial=false
            String specialSeed = rig.findSpecialSeed(1L);
            rig.setSeed(specialSeed);
            rig.advance();
            assertTrue(rig.countPredetermined() == 1);

            // doi rules giua phien: neu tinh lai thi se ra ket qua khac
            rig.config.rules.disableSpecial = true;
            assertFalse(ProvablyFair.roll(1L, specialSeed, true).outcome()
                    == ProvablyFair.Outcome.SPECIAL);

            rig.placeBetAndSettle();
            TaiXiuRepository.SessionRecord settled =
                    rig.db.sync(() -> rig.repository.findSession(1L)).orElseThrow();
            assertEquals("SPECIAL", settled.result(),
                    "phai dung ket qua da chot luc mo phien");
        } finally {
            rig.close();
        }
    }

    @Test
    void setresultCuaAdminVanGhiDeVaDuocDanhDau(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, false, "predetermined");
        try {
            rig.advance();
            rig.db.sync(() -> rig.engine.setResult(1L, 1, 1, 1));
            TaiXiuRepository.SessionRecord settled =
                    rig.db.sync(() -> rig.repository.findSession(1L)).orElseThrow();
            assertEquals(3, settled.total());
            assertTrue(settled.adminOverride(), "can thiep admin phai duoc danh dau");
        } finally {
            rig.close();
        }
    }

    @Test
    void webhookKetThucGhiAiDatBenNaoVaLaiLoBaoNhieu(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, false, "settled");
        try {
            rig.advance();
            rig.placeBets("Jok", "TAI", 100, "Mia", "XIU", 300);

            JsonObject session = rig.payloadOf("session.settled").getAsJsonObject("session");
            assertEquals(2, session.get("betCount").getAsInt());
            var bets = session.getAsJsonArray("bets");
            JsonObject mia = bets.get(0).getAsJsonObject();
            JsonObject jok = bets.get(1).getAsJsonObject();
            assertEquals("Mia", mia.get("name").getAsString());
            assertEquals("XIU", mia.get("side").getAsString());
            assertEquals(300, mia.get("stake").getAsLong());
            assertEquals("WIN", mia.get("result").getAsString());
            assertEquals(585, mia.get("payout").getAsLong());
            assertEquals(285, mia.get("profit").getAsLong());
            assertEquals("Jok", jok.get("name").getAsString());
            assertEquals("LOSE", jok.get("result").getAsString());
            assertEquals(-100, jok.get("profit").getAsLong());
        } finally {
            rig.close();
        }
    }

    @Test
    void exposeSeedTrueThiPayloadCoHashNhungKhongCoSeed(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, true, "predetermined");
        try {
            rig.advance();
            JsonObject session = rig.predeterminedPayload().getAsJsonObject("session");
            assertEquals(rig.hash(), session.get("seedHash").getAsString());
            assertFalse(session.has("seedRevealed"));
            assertFalse(rig.predeterminedPayload().toString().contains(rig.seed()));
        } finally {
            rig.close();
        }
    }

    private static final class Rig implements AutoCloseable {
        private final DatabaseManager db;
        private final TaiXiuRepository repository;
        private final TaiXiuConfig config;
        private final AtomicLong clock = new AtomicLong(1_000_000L);
        private final TaiXiuEngine engine;
        private final WebhookConfig webhook = new WebhookConfig();
        private MutableRandom random = new MutableRandom(fixedSeed());

        private Rig(Path dir, boolean exposeSeed, String... events) throws Exception {
            db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            config = new TaiXiuConfig();
            config.rules.taxPercent = 5; // cong legacy
            config.session.durationSeconds = 10;
            config.session.lockBeforeEndSeconds = 1;
            config.session.nextSessionDelaySeconds = 0;
            config.session.autoStart = true;
            config.fairness.exposeSeed = exposeSeed;
            webhook.enabled = true;
            webhook.url = "https://hooks.example.test/webhook";
            webhook.format = "json";
            webhook.events.clear();
            webhook.events.addAll(List.of(events));
            WebhookPayloadBuilder payloads = new WebhookPayloadBuilder(() -> webhook,
                    () -> config.fairness.exposeSeed);
            engine = new TaiXiuEngine(repository, (name, amount, reason, key, actor) -> true,
                    () -> config, payloads, TaiXiuNotifier.NOOP, new DisplayBus(),
                    clock::get, random);
        }

        private void setSeed(String seed) {
            random.setBytes(HexFormat.of().parseHex(seed));
        }

        private String seed() {
            return HexFormat.of().formatHex(random.bytes);
        }

        private String hash() {
            return ProvablyFair.seedHash(seed());
        }

        private TaiXiuEngine.AdvanceResult advance() throws Exception {
            return db.sync(engine::advance);
        }

        private void placeBetAndSettle() throws Exception {
            TaiXiuRepository.SessionRecord session =
                    db.sync(repository::latestSession).orElseThrow();
            repository.inTransaction(() -> {
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        session.id(), "Jok", "TAI", 100, "ACTIVE", clock.get()));
                repository.adjustBank(100, "BET", "test:" + session.id(), "Jok", clock.get());
                return null;
            });
            settle();
        }

        private void placeBets(String first, String firstSide, long firstStake,
                              String second, String secondSide, long secondStake)
                throws Exception {
            TaiXiuRepository.SessionRecord session =
                    db.sync(repository::latestSession).orElseThrow();
            repository.inTransaction(() -> {
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        session.id(), first, firstSide, firstStake, "ACTIVE", clock.get()));
                repository.adjustBank(firstStake, "BET", "test:" + session.id(), first,
                        clock.get());
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        session.id(), second, secondSide, secondStake, "ACTIVE", clock.get()));
                repository.adjustBank(secondStake, "BET", "test:" + session.id(), second,
                        clock.get());
                return null;
            });
            settle();
        }

        private void settle() throws Exception {
            TaiXiuRepository.SessionRecord session =
                    db.sync(repository::latestSession).orElseThrow();
            clock.set(session.lockAt());
            db.sync(engine::advance);
            clock.set(session.closesAt());
            db.sync(engine::advance);
        }

        private JsonObject payloadOf(String type) throws Exception {
            String payload = db.sync(() -> repository.listOutbox(null, 100)).stream()
                    .filter(row -> type.equals(row.type()))
                    .map(TaiXiuRepository.OutboxRecord::payload)
                    .findFirst().orElseThrow();
            return JsonParser.parseString(payload).getAsJsonObject();
        }

        private int countPredetermined() throws Exception {
            return db.sync(() -> repository.listOutbox(null, 100)).stream()
                    .filter(row -> "session.predetermined".equals(row.type()))
                    .toList().size();
        }

        private JsonObject predeterminedPayload() throws Exception {
            String payload = db.sync(() -> repository.listOutbox(null, 100)).stream()
                    .filter(row -> "session.predetermined".equals(row.type()))
                    .map(TaiXiuRepository.OutboxRecord::payload)
                    .findFirst().orElseThrow();
            return JsonParser.parseString(payload).getAsJsonObject();
        }

        private String findSpecialSeed(long sessionId) {
            for (int i = 0; i < 4_096; i++) {
                byte[] bytes = new byte[32];
                new java.util.Random(i).nextBytes(bytes);
                String candidate = HexFormat.of().formatHex(bytes);
                if (ProvablyFair.roll(sessionId, candidate, false).outcome()
                        == ProvablyFair.Outcome.SPECIAL) {
                    return candidate;
                }
            }
            throw new IllegalStateException("Khong tim duoc seed SPECIAL");
        }

        @Override
        public void close() {
            db.close();
        }
    }

    private static byte[] fixedSeed() {
        byte[] bytes = new byte[32];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) i;
        }
        return bytes;
    }

    private static final class MutableRandom extends SecureRandom {
        private byte[] bytes;

        private MutableRandom(byte[] bytes) {
            this.bytes = bytes.clone();
        }

        void setBytes(byte[] value) {
            bytes = value.clone();
        }

        @Override
        public void nextBytes(byte[] target) {
            System.arraycopy(bytes, 0, target, 0, Math.min(bytes.length, target.length));
        }
    }
}
