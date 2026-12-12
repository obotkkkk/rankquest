package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U2: nguoi choi khong duoc thay seed_hash/seedHex o bat ky dau khi exposeSeed=false.
 */
class SeedHiddenTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    /** (i) Quet moi chuoi di ra trong ca vong doi phien. */
    @Test
    void khongCoSeedTrongMoiChuoiDiRa(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, config(false), TaiXiuEventPublisher.DISABLED);
        try {
            rig.runFullLifecycle(true);

            List<String> texts = new ArrayList<>(rig.notifier.messages);
            TaiXiuRepository.SessionRecord session =
                    rig.db.sync(rig.repository::latestSession).orElseThrow();
            List<TaiXiuRepository.BetRecord> bets =
                    rig.db.sync(() -> rig.repository.listBets(session.id(), null));
            texts.addAll(TaiXiuCommands.infoMessages(session, bets, null,
                    rig.display.current(), false, rig.clock.get()));
            texts.add(TaiXiuCommands.historyLine(session, false));
            texts.addAll(TaiXiuCommands.rulesMessages(false));

            assertTrue(texts.size() > 6, "phai co du tin nhan de quet: " + texts);
            assertNoSeedForPlayer("chuoi di ra", texts);
        } finally {
            rig.close();
        }
    }

    /** (ii) Webhook json + discord khong chua seed, ke ca sau reload va khi retry tu outbox. */
    @Test
    void webhookKhongChuaSeed(@TempDir Path dir) throws Exception {
        WebhookConfig webhook = new WebhookConfig();
        webhook.enabled = true;
        webhook.url = "https://hooks.example.test/webhook";
        webhook.format = "json";
        webhook.events.add("opened");
        webhook.events.add("settled");
        webhook.events.add("voided");
        Rig rig = new Rig(dir, config(false), new WebhookPayloadBuilder(() -> webhook,
                () -> false));
        try {
            rig.runFullLifecycle(false);
            List<String> payloads = rig.db.sync(() -> rig.repository.listOutbox(null, 100))
                    .stream().map(TaiXiuRepository.OutboxRecord::payload).toList();
            assertFalse(payloads.isEmpty(), "phai co payload trong outbox");
            assertNoSeedForPlayer("outbox", payloads);
            for (String payload : payloads) {
                assertFalse(payload.contains("seedHash"), payload);
                assertFalse(payload.contains("seedRevealed"), payload);
            }

            // bat co sau khi payload da nam trong outbox: payload cu giu nguyen
            rig.config.fairness.exposeSeed = true;
            rig.advance();
            List<TaiXiuRepository.OutboxRecord> after = rig.db.sync(
                    () -> rig.repository.listOutbox(null, 100));
            for (TaiXiuRepository.OutboxRecord row : after.subList(0, payloads.size())) {
                assertFalse(row.payload().contains(HASH), row.payload());
            }

            // discord: khong co field "Seed hash"
            WebhookConfig discord = new WebhookConfig();
            discord.enabled = true;
            discord.url = "https://hooks.example.test/webhook";
            discord.format = "discord";
            WebhookPayloadBuilder builder = new WebhookPayloadBuilder(() -> discord,
                    () -> false);
            TaiXiuRepository.SessionRecord opened = new TaiXiuRepository.SessionRecord(
                    8L, "OPEN", SEED, HASH, null, null, null, null, null, null, false,
                    1L, 2L, 3L, null, null);
            TaiXiuRepository.SessionRecord settled = new TaiXiuRepository.SessionRecord(
                    9L, "SETTLED", SEED, HASH, SEED, 3, 2, 2, 7, "XIU", false,
                    1L, 2L, 3L, 4L, 5L);
            TaiXiuRepository.SessionRecord voided = new TaiXiuRepository.SessionRecord(
                    10L, "VOID", SEED, HASH, null, null, null, null, null, null, false,
                    1L, 2L, 3L, null, null);
            for (String event : List.of("session.opened", "session.settled", "session.voided")) {
                TaiXiuRepository.SessionRecord session = switch (event) {
                    case "session.opened" -> opened;
                    case "session.settled" -> settled;
                    default -> voided;
                };
                String payload = builder.payload(event, "event-id", session, List.of(), 10);
                assertFalse(payload.contains("Seed hash"), payload);
                assertNoSeedForPlayer("discord " + event, List.of(payload));
            }
        } finally {
            rig.close();
        }
    }

    /** (iii) log/audit/exception/toString khong chua seed. */
    @Test
    void logAuditExceptionToStringKhongChuaSeed(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, config(false), TaiXiuEventPublisher.DISABLED);
        try {
            rig.runFullLifecycle(true);

            String session = rig.db.sync(rig.repository::latestSession).orElseThrow().toString();
            assertNoSeedValue("toString SessionRecord", List.of(session));
            assertTrue(session.contains("seed=***"), session);
            String draft = new TaiXiuRepository.SessionDraft("OPEN", SEED, HASH, 1, 2, 3)
                    .toString();
            assertNoSeedValue("toString SessionDraft", List.of(draft));
            assertTrue(draft.contains("seed=***"), draft);

            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> ProvablyFair.seedHash("khong-phai-seed"));
            assertNoSeedValue("exception", List.of(String.valueOf(error.getMessage())));

            assertNoSeedValue("admin_audit_logs",
                    rig.column("SELECT detail || result FROM admin_audit_logs"));
            assertNoSeedValue("taixiu_outbox", rig.column("SELECT payload FROM taixiu_outbox"));
        } finally {
            rig.close();
        }
    }

    /** (iv) /taixiu verify cua nguoi choi bi go; lenh admin khong in seed. */
    @Test
    void verifyNguoiChoiBiGoVaAdminKhongInSeed(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, config(false), TaiXiuEventPublisher.DISABLED);
        try {
            ProvablyFair.Dice dice = ProvablyFair.roll(1L, SEED, false);
            rig.insertSession(1L, "OPEN", 1_000_000L, 60_000L, 5_000L);
            rig.insertSession(2L, "OPEN", 1_100_000L, 60_000L, 5_000L);
            rig.insertSession(3L, "OPEN", 1_200_000L, 60_000L, 5_000L);
            rig.insertSession(4L, "OPEN", 1_300_000L, 60_000L, 5_000L);
            rig.repository.inTransaction(() -> {
                rig.repository.recordSessionResult(1L, dice, false, 1_060_000L);
                rig.repository.settleSession(1L, 1_060_000L);
                rig.repository.recordSessionResult(2L, ProvablyFair.fromDice(1, 1, 1),
                        false, 1_160_000L);
                rig.repository.settleSession(2L, 1_160_000L);
                rig.repository.recordSessionResult(3L, dice, true, 1_260_000L);
                return null;
            });

            TaiXiuEngine.Verification match = rig.db.sync(() -> rig.engine.verify(1L));
            TaiXiuEngine.Verification mismatch = rig.db.sync(() -> rig.engine.verify(2L));
            TaiXiuEngine.Verification override = rig.db.sync(() -> rig.engine.verify(3L));
            TaiXiuEngine.Verification open = rig.db.sync(() -> rig.engine.verify(4L));
            TaiXiuEngine.Verification missing = rig.db.sync(() -> rig.engine.verify(99L));
            assertEquals(TaiXiuEngine.VerifyStatus.MATCH, match.status());
            assertEquals(TaiXiuEngine.VerifyStatus.MISMATCH, mismatch.status());
            assertEquals(TaiXiuEngine.VerifyStatus.ADMIN_OVERRIDE, override.status());
            assertEquals(TaiXiuEngine.VerifyStatus.NOT_SETTLED, open.status());
            assertEquals(TaiXiuEngine.VerifyStatus.NOT_FOUND, missing.status());

            List<String> admin = new ArrayList<>();
            for (TaiXiuEngine.Verification verification : List.of(
                    match, mismatch, override, open, missing)) {
                admin.add(TaiXiuCommands.adminVerifyText(verification.session() == null
                        ? 99L : verification.session().id(), verification));
                assertEquals(List.of(TaiXiuMessages.VERIFY_UNAVAILABLE),
                        TaiXiuCommands.playerVerifyMessages(1L, verification, false));
            }
            assertTrue(admin.get(0).contains("KHỚP"), admin.get(0));
            assertTrue(admin.get(0).contains("3 - 2 - 2"), admin.get(0));
            assertTrue(admin.get(1).contains("KHÔNG KHỚP"), admin.get(1));
            assertTrue(admin.get(2).contains("ADMIN CAN THIỆP"), admin.get(2));
            assertTrue(admin.get(3).contains("chưa tất toán"), admin.get(3));
            assertTrue(admin.get(4).contains("Không tìm thấy phiên"), admin.get(4));
            assertNoSeedValue("lenh admin verify", admin);
        } finally {
            rig.close();
        }
    }

    /** (v) DB van luu seed/seed_hash va tinh lai khop test vector. */
    @Test
    void dbVanLuuSeedVaTinhLaiKhop(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, config(false), TaiXiuEventPublisher.DISABLED);
        try {
            rig.advance();
            List<String> rows = rig.column("SELECT seed || '|' || seed_hash FROM taixiu_sessions");
            assertEquals(List.of(SEED + "|" + HASH), rows);
            ProvablyFair.Dice dice = ProvablyFair.roll(1L, SEED, false);
            assertEquals(3, dice.first());
            assertEquals(2, dice.second());
            assertEquals(2, dice.third());
            assertEquals(7, dice.total());
            assertEquals(ProvablyFair.Outcome.XIU, dice.outcome());
        } finally {
            rig.close();
        }
    }

    /** (vi) exposeSeed=true khoi phuc dung hanh vi cu. */
    @Test
    void exposeSeedTrueKhoiPhucHanhViCu(@TempDir Path dir) throws Exception {
        Rig rig = new Rig(dir, config(true), TaiXiuEventPublisher.DISABLED);
        try {
            rig.advance();
            assertTrue(rig.notifier.messages.get(0).contains("seed_hash"), rig.notifier.messages.get(0));
            assertTrue(rig.notifier.messages.get(0).contains(HASH));

            TaiXiuRepository.SessionRecord session =
                    rig.db.sync(rig.repository::latestSession).orElseThrow();
            assertTrue(TaiXiuCommands.infoMessages(session, List.of(), null,
                    rig.display.current(), true, rig.clock.get()).stream()
                    .anyMatch(line -> line.contains(HASH)));
            assertTrue(TaiXiuCommands.historyLine(session, true).contains(HASH));
            assertTrue(TaiXiuCommands.rulesMessages(true).stream()
                    .anyMatch(line -> line.contains("Provably fair")));
        } finally {
            rig.close();
        }
    }

    /** (vii) reload doi co co hieu luc cho thong bao sau do. */
    @Test
    void reloadDoiCoCoHieuLuc(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("config.json");
        Files.writeString(file, "{\"fairness\":{\"exposeSeed\":true}}", StandardCharsets.UTF_8);
        TaiXiuConfigStore store = new TaiXiuConfigStore(configDir);

        assertTrue(TaiXiuCommands.rulesMessages(store.load().fairness.exposeSeed).stream()
                .anyMatch(line -> line.contains("Provably fair")));

        Files.writeString(file, "{\"fairness\":{\"exposeSeed\":false}}", StandardCharsets.UTF_8);
        List<String> afterReload = TaiXiuCommands.rulesMessages(
                store.reload().fairness.exposeSeed);
        assertTrue(afterReload.stream().anyMatch(line -> line.contains("không tự kiểm chứng được")));
        assertFalse(afterReload.stream().anyMatch(line -> line.contains("Provably fair")));
    }

    /** (viii) config cu thieu khoi fairness nap duoc voi mac dinh an seed. */
    @Test
    void configCuThieuFairnessDungMacDinh(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"enabled\":true,\"session\":{\"durationSeconds\":30}}",
                StandardCharsets.UTF_8);

        TaiXiuConfig loaded = new TaiXiuConfigStore(configDir).load();

        assertEquals(30, loaded.session.durationSeconds);
        assertFalse(loaded.fairness.exposeSeed);
    }

    /** Khong duoc chua gia tri seed/seed_hash o bat ky dau. */
    private static void assertNoSeedValue(String where, List<String> texts) {
        for (String text : texts) {
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            assertFalse(lower.contains(SEED), where + " lo seedHex: " + text);
            assertFalse(lower.contains(HASH), where + " lo seed_hash: " + text);
        }
    }

    /**
     * Chuoi den tay nguoi choi: khong gia tri seed, cung khong co nhan seed.
     * Cau trung thuc "seed ngau nhien luu tren may chu" van duoc phep.
     */
    private static void assertNoSeedForPlayer(String where, List<String> texts) {
        assertNoSeedValue(where, texts);
        for (String text : texts) {
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            for (String label : List.of("seed_hash", "seed hash", "seed:", "seedhex")) {
                assertFalse(lower.contains(label), where + " lo nhan '" + label + "': " + text);
            }
        }
    }

    private static TaiXiuConfig config(boolean exposeSeed) {
        TaiXiuConfig config = new TaiXiuConfig();
        config.session.durationSeconds = 10;
        config.session.lockBeforeEndSeconds = 1;
        config.session.nextSessionDelaySeconds = 0;
        config.session.autoStart = true;
        config.fairness.exposeSeed = exposeSeed;
        return config;
    }

    private static final class ListNotifier implements TaiXiuNotifier {
        private final List<String> messages = new ArrayList<>();

        @Override
        public void broadcast(String message) {
            messages.add(message);
        }

        @Override
        public void send(String playerName, String message) {
            messages.add(message);
        }

        @Override
        public void adminAlert(String message) {
            messages.add(message);
        }
    }

    private static final class Rig implements AutoCloseable {
        private final DatabaseManager db;
        private final TaiXiuRepository repository;
        private final TaiXiuConfig config;
        private final AtomicLong clock = new AtomicLong(1_000_000L);
        private final ListNotifier notifier = new ListNotifier();
        private final DisplayBus display = new DisplayBus();
        private final TaiXiuEngine engine;
        private final BetService bets;
        private final EconomyManager economy;

        private Rig(Path dir, TaiXiuConfig config, TaiXiuEventPublisher events) throws Exception {
            this.db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            this.repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            this.config = config;
            this.economy = new EconomyManager(db);
            PointLedger ledger = (name, amount, reason, key, actor) ->
                    economy.addDirect(name, amount, reason, key, actor).ok();
            this.engine = new TaiXiuEngine(repository, ledger, () -> config, events, notifier,
                    display, clock::get, new FixedSecureRandom());
            this.bets = new BetService(repository, ledger, () -> config, name -> true, notifier,
                    display, clock::get, (name, detail) -> {
                    });
        }

        private TaiXiuEngine.AdvanceResult advance() throws Exception {
            return db.sync(engine::advance);
        }

        /** Mo phien -> gia han phien trong -> dat cuoc -> khoa -> ket qua -> tat toan -> huy. */
        private void runFullLifecycle(boolean withBet) throws Exception {
            db.sync(() -> economy.addDirect("Jok", 10_000, "test.seed",
                    "test:seed:jok", "test"));
            advance();
            TaiXiuRepository.SessionRecord first =
                    db.sync(repository::latestSession).orElseThrow();
            clock.set(first.lockAt());
            assertEquals(TaiXiuEngine.AdvanceStatus.RENEWED_EMPTY, advance().status());

            TaiXiuRepository.SessionRecord renewed =
                    db.sync(repository::latestSession).orElseThrow();
            clock.set(renewed.lockAt() - 5_000L);
            if (withBet) {
                assertEquals(BetService.Status.ACCEPTED,
                        db.sync(() -> bets.bet("Jok", "TAI", 100)).status());
            } else {
                repository.inTransaction(() -> {
                    repository.insertBet(new TaiXiuRepository.BetDraft(
                            renewed.id(), "Jok", "TAI", 100, "ACTIVE", clock.get()));
                    repository.adjustBank(100, "BET", "test:manual-bet", "Jok", clock.get());
                    return null;
                });
            }

            clock.set(renewed.lockAt());
            assertEquals(TaiXiuEngine.AdvanceStatus.LOCKED, advance().status());
            clock.set(renewed.closesAt());
            assertEquals(TaiXiuEngine.AdvanceStatus.SETTLED, advance().status());
            assertEquals(TaiXiuEngine.AdvanceStatus.VOIDED, db.sync(engine::voidCurrent).status());
        }

        private void insertSession(long id, String state, long openedAt, long durationMs,
                                  long lockBeforeEndMs) throws Exception {
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(10_000, "system", openedAt);
                long created = repository.insertSession(new TaiXiuRepository.SessionDraft(
                        state, SEED, HASH, openedAt, openedAt + durationMs,
                        openedAt + durationMs - lockBeforeEndMs));
                assertEquals(id, created);
                return null;
            });
        }

        private List<String> column(String sql) throws Exception {
            return db.sync(() -> {
                List<String> values = new ArrayList<>();
                try (Statement statement = db.connection().createStatement();
                     ResultSet result = statement.executeQuery(sql)) {
                    while (result.next()) {
                        values.add(result.getString(1));
                    }
                }
                return values;
            });
        }

        @Override
        public void close() {
            db.close();
        }
    }

    private static final class FixedSecureRandom extends SecureRandom {
        @Override
        public void nextBytes(byte[] bytes) {
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) i;
            }
        }
    }
}
