package com.rankquest;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.config.ConfigManager;
import com.rankquest.permission.PermissionManager;
import com.rankquest.util.PointAmount;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomyTest {

    @Test
    void pointThapPhanGiuNguyenGiaTri(@TempDir Path dir) {
        EconomyManager eco = open(dir);
        BigDecimal input = PointAmount.parse("23324,234422");
        var add = eco.addDecimalSync("Decimal", input, "test.decimal", "decimal:test", "test");
        assertTrue(add.ok());
        assertEquals(input, eco.balanceDecimalSync("Decimal"));

        var minus = eco.subtractDecimalSync("Decimal", PointAmount.parse("324,234422"),
                "test.decimal", "decimal:subtract", "test");
        assertTrue(minus.ok());
        assertEquals(PointAmount.parse("23000"), eco.balanceDecimalSync("Decimal"));
    }

    @Test
    void integerApiDongBoVoiSoDuThapPhan(@TempDir Path dir) {
        EconomyManager eco = open(dir);
        assertTrue(eco.addSync("Sync", 250, "test.int.add", null, "test").ok());
        assertEquals(250, eco.balanceSync("Sync"));
        assertEquals(0, new BigDecimal("250").compareTo(eco.balanceDecimalSync("Sync")));

        assertTrue(eco.subtractSync("Sync", 50, "test.int.sub", null, "test").ok());
        assertEquals(200, eco.balanceSync("Sync"));
        assertEquals(0, new BigDecimal("200").compareTo(eco.balanceDecimalSync("Sync")));

        // Trộn API thập phân và API integer không được mất phần lẻ.
        assertTrue(eco.addDecimalSync("Sync", new BigDecimal("10.50"), "test.dec", "dec:sync", "test").ok());
        assertEquals(0, new BigDecimal("210.50").compareTo(eco.balanceDecimalSync("Sync")));
        assertEquals(210, eco.balanceSync("Sync"));
        assertTrue(eco.addSync("Sync", 1, "test.int.add2", null, "test").ok());
        assertEquals(0, new BigDecimal("211.50").compareTo(eco.balanceDecimalSync("Sync")));
        assertEquals(211, eco.balanceSync("Sync"));
    }

    @Test
    void soDuIntegerCuDuocBackfillSangDecimalKhiKhoiDong(@TempDir Path dir) throws Exception {
        Path base = dir.resolve("rankquest");
        DatabaseManager db = new DatabaseManager(base);
        db.init();
        try (var ps = db.connection().prepareStatement(
                "INSERT INTO points_balance(player_name, balance, balance_decimal, updated_at) "
                        + "VALUES ('legacy', 500, '0', 0) ON CONFLICT(player_name) DO UPDATE SET "
                        + "balance=500, balance_decimal='0'")) {
            ps.executeUpdate();
        }
        db.close();

        DatabaseManager db2 = new DatabaseManager(base);
        db2.init();
        EconomyManager eco2 = new EconomyManager(db2);
        assertEquals(0, new BigDecimal("500").compareTo(eco2.balanceDecimalSync("legacy")),
                "So du cu phai hien ra o /point sau khi khoi dong lai");
        assertEquals(500, eco2.balanceSync("legacy"));

        // Ghi bằng API integer sau khi backfill cũng phải cập nhật cả decimal.
        assertTrue(eco2.subtractSync("legacy", 100, "test.sub", null, "test").ok());
        assertEquals(0, new BigDecimal("400").compareTo(eco2.balanceDecimalSync("legacy")));
        db2.close();
    }

    private static EconomyManager open(Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);
        return eco;
    }

    @Test
    void congTruDung(@TempDir Path dir) throws Exception {
        EconomyManager eco = open(dir);

        assertEquals(0, eco.balanceSync("Jok"));
        assertEquals(100, eco.addSync("Jok", 100, "test.add", null, "test").balance());
        assertEquals(60, eco.subtractSync("Jok", 40, "test.sub", null, "test").balance());
        assertEquals(60, eco.balanceSync("jok"), "ten phai chuan hoa, cung mot vi");
    }

    @Test
    void khongChoSoDuAm(@TempDir Path dir) {
        EconomyManager eco = open(dir);
        eco.addSync("Jok", 50, "test.add", null, "test");

        EconomyManager.Result denied = eco.subtractSync("Jok", 80, "test.sub", null, "test");
        assertFalse(denied.ok(), "tru qua so du phai bi chan");
        assertEquals(50, eco.balanceSync("Jok"), "so du phai giu nguyen");
    }

    @Test
    void setIdAmBiChan(@TempDir Path dir) {
        EconomyManager eco = open(dir);
        eco.addSync("Jok", 10, "test.add", null, "test");
        assertFalse(eco.setSync("Jok", -1, "test.set", null, "test").ok());
        assertEquals(10, eco.balanceSync("Jok"));
        assertTrue(eco.setSync("Jok", 0, "test.set", null, "test").ok());
        assertEquals(0, eco.balanceSync("Jok"));
    }

    @Test
    void idempotencyKeyChiApDungMotLan(@TempDir Path dir) {
        EconomyManager eco = open(dir);
        EconomyManager.Result first = eco.addSync("Jok", 100, "quest.reward", "quest:1:jok", "system");
        assertEquals(100, first.balance());

        EconomyManager.Result second = eco.addSync("Jok", 100, "quest.reward", "quest:1:jok", "system");
        assertTrue(second.ok(), "goi lai cung key phai tra ve thanh cong (idempotent)");
        assertEquals(100, eco.balanceSync("Jok"), "khong duoc cong 2 lan");
        assertEquals(100, second.balance());
    }

    @Test
    void nhieuThreadDongThoiKhongSaiSoDu(@TempDir Path dir) throws Exception {
        EconomyManager eco = open(dir);
        int threads = 8;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger failures = new AtomicInteger();

        for (int t = 0; t < threads; t++) {
            pool.execute(() -> {
                try {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        if (!eco.addSync("Jok", 10, "test.concurrent", null, "test").ok()) {
                            failures.incrementAndGet();
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "cac thread phai xong");
        pool.shutdownNow();

        assertEquals(0, failures.get(), "khong giao dich nao duoc fail");
        assertEquals(threads * perThread * 10, eco.balanceSync("Jok"));
    }

    @Test
    void soDuConSauRestart(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest");

        DatabaseManager db1 = new DatabaseManager(configDir);
        db1.init();
        new EconomyManager(db1).addSync("Jok", 250, "test.add", null, "test");
        db1.close();

        DatabaseManager db2 = new DatabaseManager(configDir);
        db2.init();
        EconomyManager eco2 = new EconomyManager(db2);
        assertEquals(250, eco2.balanceSync("Jok"), "so du phai con sau restart");
        assertTrue(db2.version() >= 2, "schema phai >= v2");
        db2.close();
    }

    @Test
    void replayTraVeSoDuHienTai(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);

        assertTrue(eco.addSync("Jok", 100, "test", "stable-key", "test").ok());
        assertTrue(eco.setSync("Jok", 450, "test.set", null, "test").ok());
        EconomyManager.Result replay = eco.addSync("Jok", 100, "test", "stable-key", "test");
        assertTrue(replay.ok());
        assertEquals(450, replay.balance());
        assertEquals(450, eco.balanceSync("Jok"));
        db.close();
    }

    @Test
    void tranVaMinDuocChan(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);

        eco.setSync("Jok", Integer.MAX_VALUE, "test", null, "test");
        EconomyManager.Result overflow = eco.addSync("Jok", 1, "test", null, "test");
        assertFalse(overflow.ok());
        assertTrue(overflow.error().contains("vượt quá"));

        eco.setSync("Jok", 50, "test", null, "test");
        EconomyManager.Result min = eco.subtractSync("Jok", Integer.MIN_VALUE, "test", null, "test");
        assertFalse(min.ok());
        assertEquals(50, eco.balanceSync("Jok"));
        db.close();
    }

    @Test
    void asyncDbChuaSanSangCallbackMotLan(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        db.close();
        EconomyManager eco = new EconomyManager(db);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<EconomyManager.Result> result = new AtomicReference<>();

        eco.addAsync("Jok", 10, "test", null, "test", value -> {
            result.set(value);
            latch.countDown();
        });

        assertTrue(latch.await(2, TimeUnit.SECONDS));
        assertFalse(result.get().ok());
        assertEquals("DB chưa sẵn sàng", result.get().error());
    }

    @Test
    void strictIdempotencyChanKeyKhacNguoi(@TempDir Path dir) {
        Path configDir = dir.resolve("rankquest");
        ConfigManager config = new ConfigManager(configDir);
        config.load();
        config.raw().economy.strictIdempotency = true;
        PermissionManager permissions = new PermissionManager(config);
        DatabaseManager db = new DatabaseManager(configDir);
        db.init();
        EconomyManager eco = new EconomyManager(db);
        RankQuestAPI.init(config, permissions, db, eco);

        assertTrue(eco.addSync("A", 100, "test", "shared-key", "test").ok());
        EconomyManager.Result conflict = eco.addSync("B", 100, "test", "shared-key", "test");
        assertFalse(conflict.ok());
        assertTrue(conflict.error().contains("Idempotency"));
        db.close();
    }

    @Test
    void transferChanNguoiNhanTran(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);

        eco.setSync("A", 100, "test", null, "test");
        eco.setSync("B", Integer.MAX_VALUE, "test", null, "test");
        EconomyManager.Result result = eco.transferSync("A", "B", 1, "test", "test");

        assertFalse(result.ok());
        assertEquals(100, eco.balanceSync("A"));
        assertEquals(Integer.MAX_VALUE, eco.balanceSync("B"));
        db.close();
    }

    @Test
    void findTransactionDocIdempotency(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);

        eco.addSync("Jok", 123, "test.lookup", "lookup-key", "test");
        java.util.Optional<EconomyManager.TxInfo> tx = eco.findTransaction("lookup-key");
        assertTrue(tx.isPresent());
        assertEquals("jok", tx.get().player());
        assertEquals(123, tx.get().amount());
        assertEquals(123, tx.get().balanceAfter());
        assertTrue(tx.get().createdAt() > 0);
        db.close();
    }
}
