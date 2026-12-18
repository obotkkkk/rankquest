package com.rankquest;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationCompatTest {

    @Test
    void migrationMoiKhongLamMatDuLieuVaSoDuV7(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest");
        java.nio.file.Files.createDirectories(configDir);
        Path dbFile = configDir.resolve("rankquest.db");

        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath())) {
            try (Statement st = conn.createStatement()) {
                st.execute("""
                        CREATE TABLE players (
                            player_name TEXT PRIMARY KEY COLLATE NOCASE,
                            last_uuid TEXT,
                            first_seen INTEGER NOT NULL,
                            last_seen INTEGER NOT NULL
                        )
                        """);
                st.execute("""
                        CREATE TABLE points_balance (
                            player_name TEXT PRIMARY KEY COLLATE NOCASE,
                            balance INTEGER NOT NULL DEFAULT 0 CHECK (balance >= 0),
                            updated_at INTEGER NOT NULL
                        )
                        """);
                st.execute("""
                        CREATE TABLE transactions (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            player_name TEXT NOT NULL COLLATE NOCASE,
                            amount INTEGER NOT NULL,
                            balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
                            reason TEXT NOT NULL,
                            idempotency_key TEXT UNIQUE,
                            created_at INTEGER NOT NULL
                        )
                        """);
                st.execute("""
                        CREATE TABLE economy_history (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            player_name TEXT NOT NULL COLLATE NOCASE,
                            delta INTEGER NOT NULL,
                            balance_after INTEGER NOT NULL,
                            reason TEXT NOT NULL,
                            actor TEXT,
                            created_at INTEGER NOT NULL
                        )
                        """);
                st.execute("""
                        CREATE TABLE player_ranks (
                            player_name TEXT NOT NULL COLLATE NOCASE,
                            rank_id TEXT NOT NULL,
                            source TEXT NOT NULL,
                            name_override TEXT,
                            price_paid INTEGER NOT NULL DEFAULT 0,
                            acquired_at INTEGER NOT NULL,
                            PRIMARY KEY (player_name, rank_id)
                        )
                        """);
                st.execute("""
                        CREATE TABLE player_stats (
                            player_name TEXT PRIMARY KEY COLLATE NOCASE,
                            kills INTEGER NOT NULL DEFAULT 0,
                            blocks_mined INTEGER NOT NULL DEFAULT 0,
                            updated_at INTEGER NOT NULL,
                            breeds INTEGER NOT NULL DEFAULT 0,
                            crops INTEGER NOT NULL DEFAULT 0,
                            fish INTEGER NOT NULL DEFAULT 0
                        )
                        """);
                st.execute("PRAGMA user_version=7");
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO points_balance(player_name,balance,updated_at) VALUES(?,?,?)")) {
                ps.setString(1, "Legacy");
                ps.setInt(2, 1234);
                ps.setLong(3, 42L);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO transactions(player_name,amount,balance_after,reason,idempotency_key,created_at) "
                            + "VALUES(?,?,?,?,?,?)")) {
                ps.setString(1, "Legacy");
                ps.setInt(2, 100);
                ps.setInt(3, 1234);
                ps.setString(4, "legacy.sample");
                ps.setString(5, "legacy:1");
                ps.setLong(6, 42L);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO economy_history(player_name,delta,balance_after,reason,actor,created_at) "
                            + "VALUES(?,?,?,?,?,?)")) {
                ps.setString(1, "Legacy");
                ps.setInt(2, 100);
                ps.setInt(3, 1234);
                ps.setString(4, "legacy.sample");
                ps.setString(5, "system");
                ps.setLong(6, 42L);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO player_ranks(player_name,rank_id,source,acquired_at) VALUES(?,?,?,?)")) {
                ps.setString(1, "Legacy");
                ps.setString(2, "rank-old");
                ps.setString(3, "legacy");
                ps.setLong(4, 42L);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO player_stats(player_name,updated_at) VALUES(?,?)")) {
                ps.setString(1, "Legacy");
                ps.setLong(2, 42L);
                ps.executeUpdate();
            }
        }

        DatabaseManager db = new DatabaseManager(configDir);
        db.init();
        assertTrue(db.isReady());
        assertEquals(DatabaseManager.latestSchemaVersion(), db.version(),
                "schema cu phai duoc nang len phien ban hien tai");

        int balance = db.sync(() -> {
            try (var ps = db.connection().prepareStatement(
                    "SELECT balance FROM points_balance WHERE player_name='Legacy'");
                 var rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        });
        assertEquals(1234, balance);

        int[] counts = db.sync(() -> new int[]{
                count(db, "transactions"),
                count(db, "economy_history"),
                count(db, "player_ranks"),
                count(db, "player_stats")
        });
        assertEquals(1, counts[0]);
        assertEquals(1, counts[1]);
        assertEquals(1, counts[2]);
        assertEquals(1, counts[3]);

        // v13 bo sung ha tang Core services, du lieu cu khong bi mat
        assertEquals(0, count(db, "core_transactions"));
        assertEquals(0, count(db, "core_pets"));
        assertEquals(1, db.sync(() -> {
            try (var st = db.connection().createStatement();
                 var rs = st.executeQuery(
                         "SELECT COUNT(*) FROM core_accounts WHERE account_id='tax-treasury'")) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        }), "tai khoan quy thue phai duoc tao san");

        db.close();
    }

    private static int count(DatabaseManager db, String table) throws Exception {
        try (var st = db.connection().createStatement();
             var rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getInt(1) : -1;
        }
    }
}
