package com.rankquest;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseTest {

    @Test
    void migrationVaLuuBen(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest");

        DatabaseManager db = new DatabaseManager(configDir);
        db.init();
        assertTrue(db.isReady(), "DB phai san sang");
        int schemaVersion = db.version();
        assertTrue(schemaVersion >= 2, "schema phai >= v2");

        CountDownLatch latch = new CountDownLatch(1);
        db.audit("Jok", "test.action", "player1", "chi tiet", "OK");
        db.async("wait", latch::countDown);
        assertTrue(latch.await(10, TimeUnit.SECONDS), "tac vu DB phai chay xong");

        db.close();

        // Mo lai: khong duoc migrate lai tu dau, du lieu con nguyen
        DatabaseManager db2 = new DatabaseManager(configDir);
        db2.init();
        assertEquals(schemaVersion, db2.version(), "version phai giu nguyen sau restart");
        int rows = db2.sync(() -> {
            try (var st = db2.connection().createStatement();
                 var rs = st.executeQuery("SELECT COUNT(*) FROM admin_audit_logs")) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        });
        assertEquals(1, rows, "audit log phai con sau restart");
        db2.close();
    }

    @Test
    void soDuAmBiChan(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();

        db.sync(() -> {
            try (var ps = db.connection().prepareStatement(
                    "INSERT INTO points_balance(player_name, balance, updated_at) VALUES (?, ?, ?)")) {
                ps.setString(1, "player1");
                ps.setInt(2, 100);
                ps.setLong(3, 0L);
                return ps.executeUpdate();
            }
        });

        boolean rejected = false;
        try {
            db.sync(() -> {
                try (var ps = db.connection().prepareStatement(
                        "UPDATE points_balance SET balance = ? WHERE player_name = ?")) {
                    ps.setInt(1, -5);
                    ps.setString(2, "player1");
                    return ps.executeUpdate();
                }
            });
        } catch (Exception e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            rejected = cause instanceof SQLException | cause != null;
        }
        assertTrue(rejected, "CHECK (balance >= 0) phai chan so du am");
        db.close();
    }

    @Test
    void nestedSyncKhongDeadlock(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        // Goi sync() tu trong 1 tac vu DB (dung tinh huong perksFor() trong luc accept quest)
        String inside = db.sync(() -> db.sync(() -> "ok"));
        assertEquals("ok", inside);
        // va van dung duoc sau do
        int n = db.sync(() -> 1 + 1);
        assertEquals(2, n);
        db.close();
    }
}
