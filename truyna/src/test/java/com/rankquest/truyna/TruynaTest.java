package com.rankquest.truyna;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test thuan JUnit, khong can Minecraft: chi dung DatabaseManager + EconomyManager cua core. */
class TruynaTest {

    // ---------------- 1. boc tham: bo qua bot/admin ----------------

    @Test
    void bocThamBoQuaBotVaAdmin(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            TruynaConfig cfg = new TruynaConfig();
            cfg.exclude_admins = true;
            TruynaManager m = new TruynaManager(db, eco, cfg,
                    name -> name.equals("bot1"), name -> name.equals("admin1"), new Random(42));

            List<String> pool = List.of("bot1", "admin1", "alice", "bob");
            for (int i = 0; i < 100; i++) {
                String target = m.pickTarget(pool, null);
                assertNotNull(target);
                assertTrue(target.equals("alice") || target.equals("bob"),
                        "bot/admin khong duoc lam muc tieu, nhung chon: " + target);
            }

            // admin bi loai khoi pool trong DB that
            insertPlayers(db, "bot1", "admin1", "alice", "bob");
            m.ensureSchemaSync();
            TruynaState rolled = m.rollSync("test", List.of("bot1", "admin1", "alice", "bob"));
            assertNotNull(rolled);
            assertFalse(rolled.target().equals("bot1"));
            assertFalse(rolled.target().equals("admin1"));
            assertTrue(rolled.reward() >= cfg.min_reward && rolled.reward() <= cfg.max_reward);

            // bot luon bi loai
            assertEquals(null, m.pickTarget(List.of("bot1"), null));
            // moi admin + bot -> khong con ai
            assertEquals(null, m.pickTarget(List.of("bot1", "admin1"), null));
        } finally {
            db.close();
        }
    }

    @Test
    void tranhMucTieuVuaBiTruyNa(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            TruynaConfig cfg = new TruynaConfig();
            cfg.avoid_repeat_previous = true;
            TruynaManager m = new TruynaManager(db, eco, cfg,
                    name -> false, name -> false, new Random(7));

            for (int i = 0; i < 50; i++) {
                assertEquals("bob", m.pickTarget(List.of("alice", "bob"), "alice"));
                assertEquals("alice", m.pickTarget(List.of("alice", "bob"), "bob"));
            }
            // chi con dung nguoi vua bi truy na -> van phai chon (khong bo trong)
            assertEquals("alice", m.pickTarget(List.of("alice"), "alice"));

            // tat tuy chon -> van co the chon lai nguoi cu
            cfg.avoid_repeat_previous = false;
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 200; i++) {
                seen.add(m.pickTarget(List.of("alice", "bob"), "alice"));
            }
            assertTrue(seen.contains("alice"));
        } finally {
            db.close();
        }
    }

    // ---------------- 2. tra thuong dung 1 lan (idempotency) ----------------

    @Test
    void traThuongDungMotLan(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            TruynaConfig cfg = new TruynaConfig();
            TruynaManager m = new TruynaManager(db, eco, cfg,
                    name -> false, name -> false, new Random(11));
            m.ensureSchemaSync();

            TruynaState state = m.setTargetSync("alice", 15000, "test");
            assertNotNull(state);
            assertEquals(TruynaStatus.ACTIVE, state.status());
            assertEquals(15000, state.reward());

            TruynaManager.ClaimResult first = m.claimSync(state.sessionId(), "Hunter");
            assertTrue(first.claimed());
            assertEquals(15000, first.reward());
            assertEquals(15000, eco.balanceSync("hunter"));

            // lan 2 tren cung phien: khong con ACTIVE -> khong trao
            TruynaManager.ClaimResult second = m.claimSync(state.sessionId(), "Hunter");
            assertFalse(second.claimed());
            assertEquals(15000, eco.balanceSync("hunter"));

            // gia lap phien bi mo lai ACTIVE (retry/restart) -> idempotency key van chan cong trung
            db.sync(() -> {
                try (var ps = db.connection().prepareStatement(
                        "UPDATE truyna_state SET status = 'ACTIVE' WHERE session_id = ?")) {
                    ps.setString(1, state.sessionId());
                    ps.executeUpdate();
                }
                return null;
            });
            TruynaManager.ClaimResult third = m.claimSync(state.sessionId(), "Hunter");
            assertTrue(third.claimed(), "DB cho phep chuyen trang thai lai (mo phong retry)");
            assertEquals(15000, eco.balanceSync("hunter"),
                    "idempotency key truyna:<session>:<killer> phai chan viec cong trung");

            // nguoi khac khong cuop duoc thuong cua phien da CLAIMED
            TruynaManager.ClaimResult other = m.claimSync(state.sessionId(), "Other");
            assertFalse(other.claimed());
            assertEquals(0, eco.balanceSync("other"));
        } finally {
            db.close();
        }
    }

    // ---------------- 3. ACTIVE -> CLAIMED sau khi bi ha guc ----------------

    @Test
    void chuyenTrangThaiActiveSangClaimed(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            TruynaConfig cfg = new TruynaConfig();
            TruynaManager m = new TruynaManager(db, eco, cfg,
                    name -> false, name -> false, new Random(3));
            m.ensureSchemaSync();

            TruynaState state = m.rollSync("test", List.of("alice"));
            assertNotNull(state);
            assertEquals("alice", state.target());
            assertEquals(TruynaStatus.ACTIVE, state.status());
            assertTrue(state.isActive(System.currentTimeMillis()));

            TruynaManager.ClaimResult claim = m.claimSync(state.sessionId(), "bob");
            assertTrue(claim.claimed());
            assertEquals("alice", claim.victim());
            assertEquals("bob", claim.killer());

            TruynaState after = m.current();
            assertNotNull(after);
            assertEquals(TruynaStatus.CLAIMED, after.status());
            assertEquals("bob", after.claimedBy());
            assertTrue(after.claimedAt() > 0);
            assertFalse(after.isActive(System.currentTimeMillis()));
            assertEquals(state.reward(), eco.balanceSync("bob"));
        } finally {
            db.close();
        }
    }

    // ---------------- 4. tinh thoi gian dem nguoc ----------------

    @Test
    void tinhThoiGianDemNguoc() {
        assertEquals("00:00:00", TruynaTime.hms(-5000));
        assertEquals("00:00:59", TruynaTime.hms(59_000));
        assertEquals("01:01:01", TruynaTime.hms(3_661_000));
        assertEquals("24:00:00", TruynaTime.hms(TruynaTime.DAY_MS));
        assertEquals("25:30:00", TruynaTime.hms(25L * 3600L * 1000L + 30L * 60L * 1000L));

        ZoneId vn = ZoneId.of("Asia/Ho_Chi_Minh");
        long tenAm = ZonedDateTime.of(2026, 1, 1, 10, 0, 0, 0, vn).toInstant().toEpochMilli();
        long nuaDemMai = ZonedDateTime.of(2026, 1, 2, 0, 0, 0, 0, vn).toInstant().toEpochMilli();

        // reset co dinh 00:00
        assertEquals(nuaDemMai, TruynaTime.nextBoundary(tenAm, 0, 0, vn));
        // dung luc 00:00 -> moc ke tiep la ngay mai
        assertEquals(nuaDemMai, TruynaTime.nextBoundary(nuaDemMai - 1, 0, 0, vn));
        assertEquals(ZonedDateTime.of(2026, 1, 3, 0, 0, 0, 0, vn).toInstant().toEpochMilli(),
                TruynaTime.nextBoundary(nuaDemMai, 0, 0, vn));

        // che do interval: dung 24h ke tu luc chon
        assertEquals(tenAm + TruynaTime.DAY_MS, TruynaTime.expiresAt(tenAm, false, 0, 0, vn));
        // che do fixed: den 00:00 ke tiep
        assertEquals(nuaDemMai, TruynaTime.expiresAt(tenAm, true, 0, 0, vn));
    }

    // ---------------- 5. config / cau thong bao ----------------

    @Test
    void cauHinhVaCauThongBao() {
        TruynaConfig cfg = new TruynaConfig();
        cfg.min_reward = 20000;
        cfg.max_reward = 10000;
        cfg.normalize();
        assertEquals(10000, cfg.minReward(), "min/max bi nguoc phai duoc chuan hoa");
        assertEquals(20000, cfg.maxReward());
        assertFalse(cfg.fixedMode());
        cfg.reset_mode = "fixed";
        assertTrue(cfg.fixedMode());

        String out = TruynaText.fill("§c{target} §e{reward} §7{time}",
                "target", "Jok", "reward", "15000", "time", "01:02:03");
        assertEquals("§cJok §e15000 §701:02:03", out);
        assertEquals("", TruynaText.fill(null, "a", "b"));
    }

    // ---------------- helper ----------------

    private static DatabaseManager openDb(Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        return db;
    }

    private static void insertPlayers(DatabaseManager db, String... names) throws Exception {
        db.sync(() -> {
            try (var ps = db.connection().prepareStatement(
                    "INSERT OR IGNORE INTO players(player_name, first_seen, last_seen) VALUES (?, 0, 0)")) {
                for (String name : names) {
                    ps.setString(1, name);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }
}
