package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U1: kiem chung ca duong di that (engine -> DisplayBus -> CountdownRenderer) bang dong ho gia.
 * Nam test duoi day chinh la nam loi da tai hien o U0, nay phai dung.
 */
class CountdownDisplayIntegrationTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    /** (1) Gia han phien trong: dung mot lan dat lai, khong nhap nhay. */
    @Test
    void giaHanPhienTrongResetMotLanSach(@TempDir java.nio.file.Path dir) throws Exception {
        Harness harness = new Harness(dir, config(10, 1));
        try {
            harness.advance();
            List<Long> shown = new ArrayList<>();
            List<String> texts = new ArrayList<>();
            record(harness, shown, texts);
            for (int i = 0; i < 90; i++) {
                harness.time.advance(100L);
                harness.advance();
                record(harness, shown, texts);
            }

            long increases = 0;
            for (int i = 1; i < shown.size(); i++) {
                if (shown.get(i) > shown.get(i - 1)) {
                    increases++;
                    assertEquals(10L, shown.get(i), "dat lai phai ve dung cua so khoa: " + shown);
                    assertTrue(texts.get(i).contains("phiên được gia hạn"), texts.get(i));
                }
            }
            assertEquals(1, increases, "chi duoc dat lai mot lan: " + shown);
            assertEquals(10, shown.size(), "moi giay hien thi dung mot lan: " + shown);
        } finally {
            harness.close();
        }
    }

    /** (2) Dong ho tuong nhay 10 phut khong lam so giay nhay. */
    @Test
    void dongHoTuongNhayKhongLamSoGiayNhay(@TempDir java.nio.file.Path dir) throws Exception {
        Harness harness = new Harness(dir, config(60, 5));
        try {
            harness.insertOpenSession(60_000L, 5_000L, 100, "TAI");
            harness.time.advance(2_000L);
            harness.advance();
            long before = seconds(harness.poll());

            harness.time.jumpWall(-600_000L);
            harness.advance();
            assertNull(harness.poll(), "khong duoc ve lai khi moc khong doi");

            harness.time.advance(1_000L);
            harness.advance();
            assertEquals(before - 1, seconds(harness.poll()),
                    "sau khi dong ho tuong nhay, dem nguoc tiep tuc dung nhip");
        } finally {
            harness.close();
        }
    }

    /** (3) Tra thuong bi ket: thanh hien "Dang tra thuong", khong dem sai. */
    @Test
    void thanhDemNguocKhongTreoKhiTraThuongKet(@TempDir java.nio.file.Path dir) throws Exception {
        Harness harness = new Harness(dir, config(60, 5),
                (name, amount, reason, key, actor) -> !"taixiu.payout".equals(reason));
        try {
            harness.insertOpenSession(60_000L, 5_000L, 100, "XIU");
            harness.advance();

            harness.time.advance(60_000L);
            assertEquals(TaiXiuEngine.AdvanceStatus.WAITING_FOR_PAYOUT, harness.advance().status());
            CountdownRenderer.Frame frame = harness.poll();
            assertEquals(DisplayState.State.RESULTED, harness.display.current().state());
            assertTrue(frame.text().contains("Đang trả thưởng"), frame.text());

            harness.time.advance(30_000L);
            assertEquals(TaiXiuEngine.AdvanceStatus.WAITING_FOR_PAYOUT, harness.advance().status());
            assertNull(harness.poll(), "noi dung khong doi thi khong ve lai");
            assertEquals(DisplayState.State.RESULTED, harness.display.current().state());
        } finally {
            harness.close();
        }
    }

    /** (4) OPEN dem nguoc toi lock_at, khong phai closes_at. */
    @Test
    void trangThaiOpenDemNguocToiLockAt(@TempDir java.nio.file.Path dir) throws Exception {
        Harness harness = new Harness(dir, config(60, 5));
        try {
            harness.insertOpenSession(60_000L, 5_000L, 100, "TAI");
            harness.time.advance(20_000L);
            harness.advance();

            CountdownRenderer.Frame frame = harness.poll();
            assertEquals(35L, seconds(frame));
            assertTrue(frame.text().contains("Còn §e35s§7 để đặt cược"), frame.text());
        } finally {
            harness.close();
        }
    }

    /** (5) Hai lan advance trong cung mot giay hien thi chi gui mot goi. */
    @Test
    void khongGuiGoiKhiSoGiayKhongDoi(@TempDir java.nio.file.Path dir) throws Exception {
        Harness harness = new Harness(dir, config(60, 5));
        try {
            harness.insertOpenSession(60_000L, 5_000L, 100, "TAI");
            harness.time.advance(2_000L);
            harness.advance();
            assertEquals(53L, seconds(harness.poll()));

            harness.time.advance(100L);
            harness.advance();
            assertNull(harness.poll());
        } finally {
            harness.close();
        }
    }

    private static void record(Harness harness, List<Long> seconds, List<String> texts) {
        CountdownRenderer.Frame frame = harness.poll();
        if (frame != null) {
            seconds.add(parseSeconds(frame));
            texts.add(frame.text());
        }
    }

    private static long seconds(CountdownRenderer.Frame frame) {
        return parseSeconds(frame);
    }

    private static long parseSeconds(CountdownRenderer.Frame frame) {
        assertTrue(frame != null, "phai co frame");
        String text = frame.text();
        int marker = text.indexOf("§e");
        assertTrue(marker >= 0, "frame phai co so giay: " + text);
        int start = marker + 2;
        int end = start;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        return Long.parseLong(text.substring(start, end));
    }

    private static TaiXiuConfig config(int durationSeconds, int lockBeforeEndSeconds) {
        TaiXiuConfig config = new TaiXiuConfig();
        config.session.durationSeconds = durationSeconds;
        config.session.lockBeforeEndSeconds = lockBeforeEndSeconds;
        config.session.autoStart = true;
        config.session.nextSessionDelaySeconds = 0;
        return config;
    }

    private static final class FakeTime {
        private long nanos = 5_000_000_000L;
        private long millis = 1_700_000_000_000L;

        LongSupplier nanoTime() {
            return () -> nanos;
        }

        LongSupplier wallClock() {
            return () -> millis;
        }

        void advance(long millisToAdd) {
            nanos += millisToAdd * 1_000_000L;
            millis += millisToAdd;
        }

        void jumpWall(long millisToAdd) {
            millis += millisToAdd;
        }
    }

    private static final class Harness implements AutoCloseable {
        private final FakeTime time = new FakeTime();
        private final DatabaseManager db;
        private final TaiXiuRepository repository;
        private final DisplayBus display = new DisplayBus();
        private final CountdownRenderer renderer =
                new CountdownRenderer(time.nanoTime(), time.wallClock());
        private final TaiXiuConfig config;
        private final TaiXiuEngine engine;

        private Harness(java.nio.file.Path dir, TaiXiuConfig config) throws Exception {
            this(dir, config, null);
        }

        private Harness(java.nio.file.Path dir, TaiXiuConfig config, PointLedger ledger)
                throws Exception {
            this.db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            this.repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            this.config = config;
            PointLedger defaultLedger = ledger;
            if (defaultLedger == null) {
                EconomyManager economy = new EconomyManager(db);
                defaultLedger = (name, amount, reason, key, actor) ->
                        economy.addDirect(name, amount, reason, key, actor).ok();
            }
            this.engine = new TaiXiuEngine(repository, defaultLedger, () -> config,
                    TaiXiuEventPublisher.DISABLED, TaiXiuNotifier.NOOP, display,
                    time.wallClock(), new FixedSecureRandom());
        }

        private void insertOpenSession(long durationMs, long lockBeforeEndMs, long amount,
                                       String side) throws Exception {
            long openedAt = time.wallClock().getAsLong();
            repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(10_000, "system", openedAt);
                long id = repository.insertSession(new TaiXiuRepository.SessionDraft(
                        "OPEN", SEED, HASH, openedAt, openedAt + durationMs,
                        openedAt + durationMs - lockBeforeEndMs));
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        id, "Jok", side, amount, "ACTIVE", openedAt));
                repository.adjustBank(amount, "BET", "session:" + id, "Jok", openedAt);
                return null;
            });
        }

        private TaiXiuEngine.AdvanceResult advance() throws Exception {
            return db.sync(engine::advance);
        }

        private CountdownRenderer.Frame poll() {
            return renderer.poll(display.current());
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
