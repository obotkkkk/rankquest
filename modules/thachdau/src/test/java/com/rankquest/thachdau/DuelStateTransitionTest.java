package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bang chuyen trang thai hop le (ghi trong README):
 * STAKING -> ACTIVE | CANCELLED; ACTIVE -> FINISHED | DRAW; cac chuyen khac bi cam.
 */
class DuelStateTransitionTest {

    private static final long NOW = 1_700_000_000_000L;

    private DuelRepository ready(Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        repository.registerMigrations();
        db.sync(() -> null);
        return repository;
    }

    private long staking(DuelRepository repository) throws Exception {
        return repository.inTransaction(() -> repository.insertDuel("An", "Binh", 1000, NOW));
    }

    private long active(DuelRepository repository) throws Exception {
        return repository.inTransaction(() -> {
            long id = repository.insertDuel("An", "Binh", 1000, NOW);
            repository.markStake(id, DuelSide.A, 1000);
            repository.markStake(id, DuelSide.B, 1000);
            assertTrue(repository.activate(id, NOW, NOW + 60_000));
            return id;
        });
    }

    @Test
    void stakingChiSangActiveHoacCancelled(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);
        long id = staking(repository);

        repository.inTransaction(() -> {
            assertFalse(repository.finish(id, "An", "Binh", "x", 0, 1000, NOW),
                    "STAKING khong duoc sang FINISHED");
            assertFalse(repository.markDraw(id, "x", NOW), "STAKING khong duoc sang DRAW");
            assertFalse(repository.markPrizePaid(id, 1000), "STAKING chua co thuong de tra");
            assertTrue(repository.cancel(id, "huy", NOW), "STAKING -> CANCELLED hop le");
            return null;
        });

        repository.inTransaction(() -> {
            long other = repository.insertDuel("An", "Binh", 1000, NOW);
            repository.markStake(other, DuelSide.A, 1000);
            repository.markStake(other, DuelSide.B, 1000);
            assertTrue(repository.activate(other, NOW, NOW + 60_000), "STAKING -> ACTIVE hop le");
            return null;
        });
    }

    @Test
    void activeChiSangFinishedHoacDraw(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);
        long id = active(repository);

        repository.inTransaction(() -> {
            assertFalse(repository.cancel(id, "huy", NOW),
                    "ACTIVE KHONG duoc huy truc tiep - phai qua DRAW");
            assertFalse(repository.activate(id, NOW, NOW + 1),
                    "ACTIVE khong kich hoat lai");
            assertFalse(repository.markStake(id, DuelSide.A, 500), "ACTIVE khong nhan them cuoc");
            assertTrue(repository.markDraw(id, "hoa", NOW), "ACTIVE -> DRAW hop le");
            return null;
        });

        long other = active(repository);
        repository.inTransaction(() -> {
            assertTrue(repository.finish(other, "An", "Binh", "x", 100, 900, NOW),
                    "ACTIVE -> FINISHED hop le");
            return null;
        });
    }

    @Test
    void finishedChiTraThuongMotLan(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);
        long id = active(repository);
        repository.inTransaction(() -> {
            repository.finish(id, "An", "Binh", "x", 100, 1900, NOW);
            return null;
        });

        repository.inTransaction(() -> {
            assertFalse(repository.cancel(id, "x", NOW), "FINISHED khong huy");
            assertFalse(repository.markDraw(id, "x", NOW), "FINISHED khong hoa");
            assertFalse(repository.activate(id, NOW, NOW + 1), "FINISHED khong kich hoat lai");
            assertFalse(repository.finish(id, "Binh", "An", "x", 100, 1900, NOW),
                    "FINISHED khong doi ket qua");
            assertTrue(repository.markPrizePaid(id, 1900));
            assertFalse(repository.markPrizePaid(id, 1900), "khong danh dau tra thuong hai lan");
            return null;
        });
    }

    @Test
    void drawVaCancelledLaTrangThaiCuoi(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);
        long drawn = active(repository);
        long cancelled = staking(repository);

        repository.inTransaction(() -> {
            repository.markDraw(drawn, "hoa", NOW);
            repository.cancel(cancelled, "huy", NOW);
            assertFalse(repository.activate(drawn, NOW, NOW + 1), "DRAW khong kich hoat lai");
            assertFalse(repository.finish(drawn, "An", "Binh", "x", 0, 0, NOW), "DRAW khong finish");
            assertFalse(repository.cancel(drawn, "x", NOW), "DRAW khong huy");
            assertFalse(repository.activate(cancelled, NOW, NOW + 1), "CANCELLED khong kich hoat");
            assertFalse(repository.finish(cancelled, "An", "Binh", "x", 0, 0, NOW),
                    "CANCELLED khong finish");
            assertFalse(repository.markDraw(cancelled, "x", NOW), "CANCELLED khong hoa");
            return null;
        });
    }

    @Test
    void refundChiKhiDaTruVaChuaHoan(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);
        long id = active(repository);

        repository.inTransaction(() -> {
            assertTrue(repository.markRefund(id, DuelSide.A, 1000));
            assertFalse(repository.markRefund(id, DuelSide.A, 1000), "khong hoan hai lan");
            assertFalse(repository.markRefund(id, DuelSide.B, 500),
                    "hoan phai dung so tien da tru");
            assertTrue(repository.markRefund(id, DuelSide.B, 1000));
            return null;
        });
    }

    @Test
    void dongHoDemNguocDonDieu(@TempDir Path dir) {
        long[] nanos = {1_000_000_000L};
        long[] epoch = {NOW};
        CountdownClock clock = new CountdownClock(() -> nanos[0], () -> epoch[0]);
        clock.anchor(7L, NOW + 61_000L);

        assertEquals(61, clock.secondsLeft(7L), "lam tron len");
        nanos[0] += 5_000_000_000L;
        epoch[0] += 999_000L;
        assertEquals(56, clock.secondsLeft(7L), "chi phu thuoc nanoTime, khong nhay theo dong ho he thong");

        nanos[0] += 600_000_000_000L;
        assertEquals(0, clock.secondsLeft(7L));
        clock.forget(7L);
        assertEquals(0, clock.secondsLeft(7L));
        assertEquals(0, clock.tracked());
    }

    @Test
    void dinhDangThoiGian() {
        assertEquals("00:00", DuelTime.format(0));
        assertEquals("00:59", DuelTime.format(59));
        assertEquals("01:00", DuelTime.format(60));
        assertEquals("59:59", DuelTime.format(3599));
        assertEquals("1:01:01", DuelTime.format(3661));
        assertEquals("00:00", DuelTime.format(-5));
    }

    @Test
    void dongHoNapLaiKhiEndsAtDoi(@TempDir Path dir) {
        long[] nanos = {0L};
        long[] epoch = {NOW};
        CountdownClock clock = new CountdownClock(() -> nanos[0], () -> epoch[0]);
        clock.anchor(1L, NOW + 10_000L);
        assertEquals(10, clock.secondsLeft(1L));
        clock.anchor(1L, NOW + 20_000L);
        assertEquals(20, clock.secondsLeft(1L), "neo lai khi endsAt doi");
    }
}
