package com.rankquest;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomyTest {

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
}
