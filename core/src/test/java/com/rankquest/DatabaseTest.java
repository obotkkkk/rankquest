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

    @Test
    void auditDeniedGioiHanTanSuat(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();

        db.audit("Jok", "point.give", "Player", null, "DENIED");
        db.audit("Jok", "point.give", "Player", null, "DENIED");
        db.audit("Jok", "point.give", "Player", null, "OK");

        CountDownLatch latch = new CountDownLatch(1);
        db.async("wait.audit", latch::countDown);
        assertTrue(latch.await(10, TimeUnit.SECONDS));

        int deniedCount = db.sync(() -> {
            try (var st = db.connection().createStatement();
                 var rs = st.executeQuery(
                         "SELECT COUNT(*) FROM admin_audit_logs WHERE result='DENIED'")) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        });
        assertEquals(1, deniedCount);
        db.close();
    }

    @Test
    void inTransactionCommitVaRollback(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();

        int committed = db.inTransaction(() -> {
            try (var ps = db.connection().prepareStatement(
                    "INSERT INTO points_balance(player_name,balance,updated_at) VALUES(?,?,?)")) {
                ps.setString(1, "TxUser");
                ps.setInt(2, 77);
                ps.setLong(3, 1L);
                ps.executeUpdate();
            }
            return 77;
        });
        assertEquals(77, committed);

        assertTrue(org.junit.jupiter.api.Assertions.assertThrows(SQLException.class,
                () -> db.inTransaction(() -> {
                    try (var ps = db.connection().prepareStatement(
                            "INSERT INTO points_balance(player_name,balance,updated_at) VALUES(?,?,?)")) {
                        ps.setString(1, "RollbackUser");
                        ps.setInt(2, 88);
                        ps.setLong(3, 1L);
                        ps.executeUpdate();
                    }
                    throw new SQLException("rollback-test");
                })).getMessage().contains("rollback-test"));

        int balance = db.sync(() -> {
            try (var st = db.connection().createStatement();
                 var rs = st.executeQuery(
                         "SELECT COUNT(*) FROM points_balance WHERE player_name='RollbackUser'")) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        });
        assertEquals(0, balance);
        db.close();
    }

    @Test
    void moduleMigrationDangKySauVaIdempotent(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();

        db.registerModuleMigrations("demo", java.util.List.of(
                new String[]{"CREATE TABLE IF NOT EXISTS demo_items(id INTEGER PRIMARY KEY, value TEXT)"},
                new String[]{"CREATE INDEX IF NOT EXISTS idx_demo_value ON demo_items(value)"}
        ));
        db.registerModuleMigrations("demo", java.util.List.of(
                new String[]{"CREATE TABLE IF NOT EXISTS demo_items(id INTEGER PRIMARY KEY, value TEXT)"},
                new String[]{"CREATE INDEX IF NOT EXISTS idx_demo_value ON demo_items(value)"}
        ));

        Thread.sleep(200);
        int version = db.sync(() -> {
            try (var ps = db.connection().prepareStatement(
                    "SELECT version FROM module_schema WHERE module_id=?")) {
                ps.setString(1, "demo");
                try (var rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
        assertEquals(2, version);

        db.close();
    }

    @Test
    void moduleMigrationDangKyTruocDbKhoiTao(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.registerModuleMigrations("queued", java.util.List.<String[]>of(
                new String[]{"CREATE TABLE IF NOT EXISTS queued_items(id INTEGER PRIMARY KEY)"}
        ));
        db.init();

        Thread.sleep(200);
        int version = db.sync(() -> {
            try (var ps = db.connection().prepareStatement(
                    "SELECT version FROM module_schema WHERE module_id=?")) {
                ps.setString(1, "queued");
                try (var rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
        assertEquals(1, version);
        db.close();
    }
}
