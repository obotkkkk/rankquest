package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelRecoveryTest {

    private static final long NOW = 1_700_000_000_000L;
    private static final String A = "An";
    private static final String B = "Binh";
    private static final int START = 10_000;

    private DatabaseManager db;
    private DuelRepository repository;
    private EconomyManager economy;
    private PointGateway points;

    private void open(Path dir) throws Exception {
        db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        repository = new DuelRepository(db);
        repository.registerMigrations();
        economy = new EconomyManager(db);
        points = (player, amount, reason, key, actor) ->
                economy.addDirect(player, amount, reason, key, actor).ok();
        db.sync(() -> {
            for (String player : new String[]{A, B, "Cuong", "Dung"}) {
                economy.addDirect(player, START, "test", "seed:" + player, "test");
            }
            return null;
        });
    }

    private int balance(String player) throws Exception {
        return db.sync(() -> economy.balanceSyncOnDbThread(player));
    }

    private void debitStake(long duelId, String player, DuelSide side, int amount) throws Exception {
        assertTrue(economy.addDirect(player, -amount, DuelKeys.REASON_STAKE,
                DuelKeys.stake(duelId, player), "test").ok(), "phai tru duoc cuoc");
        assertTrue(repository.markStake(duelId, side, amount));
    }

    private DuelRecovery.Report recover() throws Exception {
        return db.sync(() -> new DuelRecovery(repository, points, NOW + 100).run());
    }

    private DuelRow row(long id) throws Exception {
        return db.sync(() -> repository.findDuel(id).orElseThrow());
    }

    @Test
    void crashTruocKhiActiveThiHuyVaHoanDuHaiBen(@TempDir Path dir) throws Exception {
        open(dir);
        long id = db.sync(() -> {
            long duelId = repository.insertDuel(A, B, 1000, NOW);
            debitStake(duelId, A, DuelSide.A, 1000);
            debitStake(duelId, B, DuelSide.B, 1000);
            return duelId;
        });
        assertEquals(START - 1000, balance(A));

        DuelRecovery.Report report = recover();

        assertTrue(report.clean());
        assertEquals(1, report.checked());
        assertEquals(2, report.refundedSides());
        assertEquals(1, report.cancelled());
        assertEquals(START, balance(A), "hoan du cuoc cho A");
        assertEquals(START, balance(B), "hoan du cuoc cho B");

        DuelRow stored = row(id);
        assertEquals(DuelState.CANCELLED, stored.state());
        assertEquals(1000L, stored.refundA());
        assertEquals(1000L, stored.refundB());
        assertEquals(1, stored.crashCount());

        DuelRecovery.Report again = recover();
        assertEquals(0, again.checked(), "khong con tran nao do");
        assertEquals(START, balance(A), "khong hoan hai lan");
        assertEquals(START, balance(B));
    }

    @Test
    void crashKhiDangActiveThiHoaVaHoanTien(@TempDir Path dir) throws Exception {
        open(dir);
        long id = db.sync(() -> {
            long duelId = repository.insertDuel(A, B, 1500, NOW);
            debitStake(duelId, A, DuelSide.A, 1500);
            debitStake(duelId, B, DuelSide.B, 1500);
            assertTrue(repository.activate(duelId, NOW, NOW + 3_600_000));
            return duelId;
        });

        DuelRecovery.Report report = recover();

        assertTrue(report.clean());
        assertEquals(1, report.drawn());
        assertEquals(START, balance(A));
        assertEquals(START, balance(B));
        DuelRow stored = row(id);
        assertEquals(DuelState.DRAW, stored.state());
        assertEquals(DuelReason.RESTART.name(), stored.resultReason());
        assertEquals(1500L, stored.refundA());
        assertEquals(1500L, stored.refundB());

        recover();
        assertEquals(START, balance(A), "chay lai khong doi tien");
        assertEquals(START, balance(B));
    }

    @Test
    void crashSauKhiChotKetQuaThiTraThuongDungMotLan(@TempDir Path dir) throws Exception {
        open(dir);
        long id = db.sync(() -> {
            long duelId = repository.insertDuel(A, B, 1000, NOW);
            debitStake(duelId, A, DuelSide.A, 1000);
            debitStake(duelId, B, DuelSide.B, 1000);
            repository.activate(duelId, NOW, NOW + 3_600_000);
            assertTrue(repository.finish(duelId, A, B, "tu vong", 100, 1900, NOW + 5_000));
            return duelId;
        });

        DuelRecovery.Report report = recover();

        assertTrue(report.clean());
        assertEquals(1, report.prizesPaid());
        assertEquals(START - 1000 + 1900, balance(A));
        assertEquals(START - 1000, balance(B));
        DuelRow stored = row(id);
        assertEquals(1900L, stored.prizePaid(), "da ghi nhan tra thuong");

        recover();
        assertEquals(START - 1000 + 1900, balance(A), "khong tra thuong hai lan");
        assertEquals(START - 1000, balance(B));
    }

    @Test
    void daGhiTienNhungChuaDanhDauCotThiKhongTraHaiLan(@TempDir Path dir) throws Exception {
        open(dir);
        long id = db.sync(() -> {
            long duelId = repository.insertDuel(A, B, 1000, NOW);
            debitStake(duelId, A, DuelSide.A, 1000);
            debitStake(duelId, B, DuelSide.B, 1000);
            // Gia lap: hoan tien A da ghi vao transactions nhung crash truoc khi danh dau cot.
            assertTrue(economy.addDirect(A, 1000, DuelKeys.REASON_REFUND,
                    DuelKeys.refund(duelId, A), "test").ok());
            return duelId;
        });

        DuelRecovery.Report report = recover();

        assertTrue(report.clean());
        assertEquals(START, balance(A), "chi hoan mot lan cho A");
        assertEquals(START, balance(B));
        DuelRow stored = row(id);
        assertEquals(1000L, stored.refundA());
        assertEquals(1000L, stored.refundB());
    }

    @Test
    void chiMotBenDaTruCuocThiChiHoanBenDo(@TempDir Path dir) throws Exception {
        open(dir);
        long id = db.sync(() -> {
            long duelId = repository.insertDuel(A, B, 800, NOW);
            debitStake(duelId, A, DuelSide.A, 800);
            return duelId;
        });

        DuelRecovery.Report report = recover();

        assertTrue(report.clean());
        assertEquals(1, report.refundedSides());
        assertEquals(START, balance(A));
        assertEquals(START, balance(B), "B chua bi tru thi khong hoan");
        DuelRow stored = row(id);
        assertEquals(800L, stored.refundA());
        assertEquals(0L, stored.refundB());
        assertEquals(DuelState.CANCELLED, stored.state());
    }

    @Test
    void loiTraCuuTriStateThiKhongCongTien(@TempDir Path dir) {
        AtomicInteger calls = new AtomicInteger();
        PointGateway fake = (player, amount, reason, key, actor) -> {
            calls.incrementAndGet();
            return true;
        };

        DuelMoney.Outcome error = DuelMoney.applyOnce(
                key -> new DuelRepository.RecoveryLookup(
                        DuelRepository.LookupStatus.ERROR, null, new SQLException("loi db")),
                fake, A, 100, DuelKeys.REASON_REFUND, "k", "test");
        assertEquals(DuelMoney.Outcome.ERROR, error);
        assertEquals(0, calls.get(), "loi tra cuu thi khong duoc cong tien");

        DuelMoney.Outcome mismatch = DuelMoney.applyOnce(
                key -> new DuelRepository.RecoveryLookup(DuelRepository.LookupStatus.FOUND,
                        new DuelRepository.EconomyTransaction(A, 50, 0, 0), null),
                fake, A, 100, DuelKeys.REASON_REFUND, "k", "test");
        assertEquals(DuelMoney.Outcome.ERROR, mismatch, "khoa da dung cho so tien khac -> dung lai");
        assertEquals(0, calls.get());
    }

    @Test
    void tongPointKhongDoiKhiKhoiPhuc(@TempDir Path dir) throws Exception {
        open(dir);
        int before = balance(A) + balance(B);
        db.sync(() -> {
            long first = repository.insertDuel(A, B, 1000, NOW);
            debitStake(first, A, DuelSide.A, 1000);
            debitStake(first, B, DuelSide.B, 1000);
            long second = repository.insertDuel("Cuong", "Dung", 700, NOW);
            debitStake(second, "Cuong", DuelSide.A, 700);
            return null;
        });

        recover();

        assertEquals(before, balance(A) + balance(B), "tong Point hai nguoi khong doi");
    }
}
