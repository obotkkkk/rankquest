package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Mo phong nhieu tran ngau nhien (mac dinh nho de CI nhanh, chay nghiem thu 100.000 tran
 * bang bien moi truong THACHDAU_SIM_DUELS=100000).
 *
 * Bat bien kiem sau moi chunk va cuoi cung:
 * (a) tong Point nguoi choi + tong phi da huy = hang so (ke ca tien nap them trong test);
 * (b) khong ai am Point;
 * (c) moi tran dung mot ket qua, moi khoa idempotency dung toi da mot lan;
 * (d) sau khoi phuc khong con tran ket o STAKING/ACTIVE/FINISHED do.
 */
class DuelSimulationTest {

    private static final long SEED = 20_260_101L;
    private static final int DEFAULT_DUELS = 3_000;
    private static final int CHUNK = 120;
    private static final int INITIAL = 1_000_000;
    private static final String[] PLAYERS = {
            "An", "Binh", "Cuong", "Dung", "Em", "Phuc",
            "Giang", "Hoa", "Khanh", "Linh", "Minh", "Nam"};

    @Test
    void moPhongTranNgauNhienBaoToanPoint(@TempDir Path dir) throws Exception {
        int duels = duels();
        long expectedTotal = (long) INITIAL * PLAYERS.length;
        try {
            Rig rig = new Rig(dir);
            rig.expectedTotal = expectedTotal;
            run(rig, duels);
        } catch (Throwable error) {
            throw new AssertionError("seed=" + SEED + " duels=" + duels, error);
        }
    }

    private void run(Rig rig, int duels) throws Exception {
        Random random = new Random(SEED);
        Counters counters = new Counters();
        long[] topUps = {0L};

        for (int done = 0; done < duels; done += CHUNK) {
            int count = Math.min(CHUNK, duels - done);
            rig.db.sync(() -> {
                for (int i = 0; i < count; i++) {
                    // Moi tran mot transaction de giam fsync (SQLite WAL: sync=NORMAL).
                    rig.repository.inTransaction(() -> {
                        oneDuel(rig, random, counters, topUps);
                        return null;
                    });
                }
                rig.expectedTotal += topUps[0];
                topUps[0] = 0L;
                return null;
            });
            if ((done / CHUNK) % 10 == 0) {
                rig.db.sync(() -> {
                    rig.checkMoneyBalance();
                    return null;
                });
            }
        }

        rig.db.sync(() -> {
            DuelRecovery.Report report = new DuelRecovery(rig.repository, rig.points,
                    rig.clock.now()).run();
            assertTrue(report.clean(), "khoi phuc cuoi phai sach: " + report.messages());
            return null;
        });
        rig.db.sync(() -> {
            rig.checkNoStuckRows();
            rig.checkMoneyBalance();
            rig.checkFullInvariants();
            return null;
        });
        System.out.println("[SIM] seed=" + SEED + " duels=" + duels + " " + counters);
    }

    private void oneDuel(Rig rig, Random random, Counters counters, long[] topUps) throws Exception {
        String a = PLAYERS[random.nextInt(PLAYERS.length)];
        String b = PLAYERS[random.nextInt(PLAYERS.length)];
        if (a.equals(b)) {
            return;
        }
        int amount = 100 + random.nextInt(201);
        for (String player : new String[]{a, b}) {
            rig.ensureBalance(player, amount, topUps);
        }
        int kind = random.nextInt(10);
        if (kind < 4) {
            if (rig.cleanDuel(a, b, amount, new DuelEvent.Death(b, random.nextBoolean() ? a : null))) {
                counters.killWins++;
            }
        } else if (kind == 4) {
            if (rig.cleanDuel(a, b, amount, new DuelEvent.Quit(a))) {
                counters.quits++;
            }
        } else if (kind == 5) {
            if (rig.cleanDuel(a, b, amount, new DuelEvent.TotemPop(a))) {
                counters.totems++;
            }
        } else if (kind == 6) {
            Long id = rig.startDuel(a, b, amount);
            if (id != null) {
                rig.clock.advance(61_000L);
                rig.engine.tick();
                counters.timeouts++;
            }
        } else if (kind == 7) {
            if (rig.cleanDuel(a, b, amount, new DuelEvent.Death(a, null),
                    new DuelEvent.Death(b, null))) {
                counters.bothDown++;
            }
        } else if (kind == 8) {
            Long duelId = rig.startDuel(a, b, amount);
            if (duelId == null) {
                return;
            }
            if (random.nextBoolean()) {
                rig.engine.adminCancel(a, "admin");
                counters.adminCancel++;
            } else {
                rig.engine.push(new DuelEvent.GamemodeChange(b));
                counters.gamemode++;
            }
            rig.engine.tick();
        } else {
            crashScenario(rig, random, a, b, amount, counters, topUps);
        }
        rig.engine.tick();
    }

    /** Gia lap crash o cac diem khac nhau, roi chay khoi phuc that. */
    private void crashScenario(Rig rig, Random random, String a, String b, int amount,
                               Counters counters, long[] topUps) throws Exception {
        int variant = random.nextInt(5);
        switch (variant) {
            case 0 -> {
                rig.repository.insertDuel(a, b, amount, rig.clock.now());
                rig.recover();
                counters.crashStaking++;
            }
            case 1 -> {
                long id = rig.repository.insertDuel(a, b, amount, rig.clock.now());
                rig.debit(id, a, amount, topUps);
                rig.repository.markStake(id, DuelSide.A, amount);
                rig.recover();
                counters.crashAfterA++;
            }
            case 2 -> {
                Long id = rig.startDuel(a, b, amount);
                if (id == null) {
                    return;
                }
                rig.recover();
                counters.crashActive++;
            }
            case 3 -> {
                Long id = rig.startDuel(a, b, amount);
                if (id == null) {
                    return;
                }
                long pool = DuelMath.pool(amount);
                long fee = DuelMath.fee(pool, rig.config.duel.feePercent);
                long prize = pool - fee;
                rig.repository.finish(id, a, b, DuelReason.DEATH.name(), fee, prize,
                        rig.clock.now());
                rig.recover();
                counters.crashAfterFinish++;
            }
            default -> {
                Long id = rig.startDuel(a, b, amount);
                if (id == null) {
                    return;
                }
                rig.repository.markDraw(id, DuelReason.ADMIN.name(), rig.clock.now());
                rig.recover();
                counters.crashAfterDraw++;
            }
        }
        rig.engine.tick();
    }

    private static int duels() {
        String raw = System.getenv("THACHDAU_SIM_DUELS");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_DUELS;
        }
        try {
            return Math.max(10, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return DEFAULT_DUELS;
        }
    }

    private static final class Counters {
        int killWins;
        int quits;
        int totems;
        int timeouts;
        int bothDown;
        int adminCancel;
        int gamemode;
        int crashStaking;
        int crashAfterA;
        int crashActive;
        int crashAfterFinish;
        int crashAfterDraw;

        @Override
        public String toString() {
            return "kill=" + killWins + " quit=" + quits + " totem=" + totems
                    + " timeout=" + timeouts + " bothDown=" + bothDown
                    + " admin=" + adminCancel + " gamemode=" + gamemode
                    + " crash[staking=" + crashStaking + " afterA=" + crashAfterA
                    + " active=" + crashActive + " afterFinish=" + crashAfterFinish
                    + " afterDraw=" + crashAfterDraw + "]";
        }
    }

    /** Bo khung: DB that, economy that, engine that (khong thong bao). */
    private static final class Rig {
        final DatabaseManager db;
        final DuelRepository repository;
        final EconomyManager economy;
        final PointGateway points;
        final ThachDauConfig config = new ThachDauConfig();
        final TestHarness.MutableClock clock = new TestHarness.MutableClock(TestHarness.START);
        final DuelEngine engine;
        long expectedTotal;

        Rig(Path dir) throws Exception {
            db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            repository = new DuelRepository(db);
            repository.registerMigrations();
            db.sync(() -> null);
            economy = new EconomyManager(db);
            points = (player, amount, reason, key, actor) ->
                    economy.addDirect(player, amount, reason, key, actor).ok();
            config.request.cooldownSeconds = 0;
            config.duel.durationMinutes = 1;
            db.sync(() -> {
                // Chi trong test mo phong: tat fsync de chay 100.000 tran nhanh.
                try (java.sql.Statement statement = db.connection().createStatement()) {
                    statement.execute("PRAGMA synchronous=OFF");
                }
                for (String player : PLAYERS) {
                    economy.addDirect(player, INITIAL, "test", "seed:" + player, "test");
                }
                return null;
            });
            engine = new DuelEngine(repository, points, economy::balanceSyncOnDbThread,
                    () -> config, DuelNotifier.NOOP, AuditSink.NOOP, clock::now);
            db.sync(() -> {
                engine.startup();
                return null;
            });
            if (!engine.isOpen()) {
                throw new IllegalStateException("engine phai mo");
            }
        }

        void ensureBalance(String player, int need, long[] topUps) throws Exception {
            int balance = economy.balanceSyncOnDbThread(player);
            if (balance >= need) {
                return;
            }
            int delta = 5_000;
            assertTrue(economy.addDirect(player, delta, "test",
                    "topup:" + player + ":" + System.nanoTime(), "test").ok());
            topUps[0] += delta;
        }

        Long startDuel(String a, String b, int amount) throws Exception {
            PlayerSnapshot first = new PlayerSnapshot(a, true, true, true, true, false);
            PlayerSnapshot second = new PlayerSnapshot(b, true, true, true, true, false);
            DuelEngine.Result request = engine.request(first, second, amount);
            if (!request.ok()) {
                return null;
            }
            DuelEngine.Result accept = engine.accept(second, first);
            return accept.ok() ? accept.duelId() : null;
        }

        boolean cleanDuel(String a, String b, int amount, DuelEvent... events) throws Exception {
            Long id = startDuel(a, b, amount);
            if (id == null) {
                return false;
            }
            for (DuelEvent event : events) {
                engine.push(event);
            }
            engine.tick();
            return true;
        }

        void debit(long duelId, String player, int amount, long[] topUps) throws Exception {
            ensureBalance(player, amount, topUps);
            assertTrue(economy.addDirect(player, -amount, DuelKeys.REASON_STAKE,
                    DuelKeys.stake(duelId, player), "test").ok());
        }

        void recover() throws Exception {
            DuelRecovery.Report report = new DuelRecovery(repository, points, clock.now()).run();
            assertTrue(report.clean(), "khoi phuc phai sach: " + report.messages());
        }

        /** Bat bien re, goi dinh ky trong luc chay. */
        void checkMoneyBalance() throws Exception {
            long burned = queryLong("SELECT COALESCE(SUM(fee), 0) FROM thachdau_duels "
                    + "WHERE state='FINISHED'");
            long balances = queryLong("SELECT COALESCE(SUM(balance), 0) FROM points_balance");
            assertEquals(expectedTotal, balances + burned,
                    "tong Point + phi da huy phai bang hang so (balances=" + balances
                            + ", burned=" + burned + ", expected=" + expectedTotal + ")");
            assertEquals(0, queryLong("SELECT COUNT(*) FROM points_balance WHERE balance < 0"),
                    "khong ai duoc am Point");
        }

        /** Bat bien nang, chi chay o cuoi. */
        void checkFullInvariants() throws Exception {
            assertEquals(0, queryLong("""
                    SELECT COUNT(*) FROM thachdau_duels
                    WHERE state IN ('FINISHED','DRAW','CANCELLED')
                      AND stake_a + stake_b <> refund_a + refund_b + prize_paid + fee
                    """), "moi tran phai can bang: cuoc = hoan + thuong + phi");
            assertEquals(0, queryLong("""
                    SELECT COUNT(*) FROM (
                        SELECT idempotency_key FROM transactions
                        WHERE idempotency_key IS NOT NULL
                        GROUP BY idempotency_key HAVING COUNT(*) > 1)
                    """), "moi khoa idempotency chi duoc dung mot lan");
            assertEquals(0, queryLong("SELECT COUNT(*) FROM thachdau_duels "
                    + "WHERE state='FINISHED' AND (winner IS NULL OR prize_paid=0)"),
                    "tran FINISHED phai co winner va da tra thuong");
            assertEquals(0, queryLong("SELECT COUNT(*) FROM thachdau_duels "
                    + "WHERE state IN ('DRAW','CANCELLED') AND (fee<>0 OR prize<>0 "
                    + "OR stake_a<>refund_a OR stake_b<>refund_b)"),
                    "hoa/huy khong thu phi va hoan du");
            assertEquals(0, queryLong("SELECT COUNT(*) FROM thachdau_duels "
                    + "WHERE state NOT IN ('FINISHED','DRAW','CANCELLED')"),
                    "khong con tran ket sau khoi phuc");
        }

        void checkNoStuckRows() throws Exception {
            assertTrue(repository.incompleteDuels().isEmpty(),
                    "sau khoi phuc khong con tran STAKING/ACTIVE");
            assertTrue(repository.finishedWithoutPrize().isEmpty(),
                    "sau khoi phuc khong con tran FINISHED thieu thuong");
            assertTrue(repository.refundsPending().isEmpty(),
                    "sau khoi phuc khong con refund do");
        }

        private long queryLong(String sql) throws Exception {
            try (Statement statement = db.connection().createStatement();
                 ResultSet result = statement.executeQuery(sql)) {
                return result.next() ? result.getLong(1) : 0L;
            }
        }
    }
}
