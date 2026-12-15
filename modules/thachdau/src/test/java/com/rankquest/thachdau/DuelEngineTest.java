package com.rankquest.thachdau;

import com.rankquest.util.NameKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelEngineTest {

    private static final String A = "An";
    private static final String B = "Binh";
    private static final String C = "Cuong";
    private static final int START = 10_000;

    private TestHarness harness(Path dir) throws Exception {
        TestHarness harness = new TestHarness(dir);
        harness.give(A, START);
        harness.give(B, START);
        harness.give(C, START);
        harness.startup();
        assertTrue(harness.engine.isOpen(), "startup phai mo module");
        return harness;
    }

    @Test
    void guiLoiMoiVaChapNhanTruCuocHaiBen(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);

        DuelEngine.Result request = h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 1000));
        assertTrue(request.ok());
        assertEquals(1, h.notifier.invites.size());
        assertEquals(Boolean.TRUE, h.notifier.canAcceptFlags.get(0));
        assertTrue(h.notifier.saidTo(A, "Đã gửi lời mời"));
        assertTrue(h.notifier.hasSound(B, SoundSlot.REQUEST));

        DuelEngine.Result accept = h.db.sync(() -> h.engine.accept(h.snap(B), h.snap(A)));
        assertTrue(accept.ok(), accept.code());
        assertEquals(9000, h.balance(A));
        assertEquals(9000, h.balance(B));
        DuelRow row = h.row(accept.duelId());
        assertEquals(DuelState.ACTIVE, row.state());
        assertEquals(1000L, row.stakeA());
        assertEquals(1000L, row.stakeB());
        assertTrue(h.notifier.broadcasts.stream().anyMatch(t -> t.contains("đã thách đấu")),
                "thong bao bat dau tran phai ra toan server");
        assertTrue(h.notifier.hasSound(A, SoundSlot.ACCEPTED));
        assertTrue(h.notifier.bars.contains("start|" + A + "|" + B));
        assertEquals(1, h.engine.activeViews().size());
        assertEquals(0, h.engine.pendingInviteCount());
    }

    @Test
    void tuChoiTraLoiHaiBenVaKhongTruTien(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));
        DuelEngine.Result reject = h.db.sync(() -> h.engine.reject(h.snap(B)));

        assertTrue(reject.ok());
        assertTrue(h.notifier.saidTo(A, "đã từ chối thách đấu"));
        assertTrue(h.notifier.saidTo(B, "Bạn đã từ chối"));
        assertTrue(h.notifier.hasSound(A, SoundSlot.REJECTED), "am tu choi phat cho nguoi thach");
        assertEquals(START, h.balance(A));
        assertEquals(START, h.balance(B));
        assertEquals(0, h.engine.pendingInviteCount());
    }

    @Test
    void loiMoiHetHanThiBaoHaiBen(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));
        h.clock.advance(h.config.request.timeoutSeconds * 1000L + 1);
        h.tick();

        assertEquals(0, h.engine.pendingInviteCount());
        assertTrue(h.notifier.saidTo(A, "đã hết hạn"));
        assertTrue(h.notifier.saidTo(B, "đã hết hạn"));
        assertEquals(START, h.balance(A));
    }

    @Test
    void cooldownChanGuiLienTiep(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));
        h.db.sync(() -> h.engine.reject(h.snap(B)));

        DuelEngine.Result again = h.db.sync(() -> h.engine.request(h.snap(A), h.snap(C), 500));
        assertFalse(again.ok());
        assertEquals("cooldown", again.code());
        assertTrue(h.notifier.saidTo(A, "nữa mới gửi được lời mời tiếp"));
        assertEquals(0, h.engine.pendingInviteCount());

        h.clock.advance(h.config.request.cooldownSeconds * 1000L + 1);
        assertTrue(h.db.sync(() -> h.engine.request(h.snap(A), h.snap(C), 500)).ok());
    }

    @Test
    void nguoiTrongTranKhongTheThachHayBiThach(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.openDuel(A, B, 500);

        assertEquals("busy_self",
                h.db.sync(() -> h.engine.request(h.snap(A), h.snap(C), 500)).code());
        assertEquals("busy_target",
                h.db.sync(() -> h.engine.request(h.snap(C), h.snap(B), 500)).code());
        assertTrue(h.notifier.saidTo(C, "đang trong một trận thách đấu"));
    }

    @Test
    void chapNhanKhiKhongDuTienThiKhongMoTran(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.setBalance(B, 100);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 1000));

        DuelEngine.Result accept = h.db.sync(() -> h.engine.accept(h.snap(B), h.snap(A)));

        assertFalse(accept.ok());
        assertEquals("insufficient_target", accept.code());
        assertEquals(START, h.balance(A));
        assertEquals(100, h.balance(B));
        assertTrue(h.db.sync(() -> h.repository.incompleteDuels()).isEmpty());
    }

    @Test
    void chapNhanLaiKiemTraDieuKienPvpVaGamemode(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));

        PlayerSnapshot noPvp = new PlayerSnapshot(B, true, false, true, true, false);
        assertEquals("pvp", h.db.sync(() -> h.engine.accept(noPvp, h.snap(A))).code());

        PlayerSnapshot creative = new PlayerSnapshot(B, true, true, false, true, false);
        assertEquals("gamemode", h.db.sync(() -> h.engine.accept(creative, h.snap(A))).code());
        assertEquals(START, h.balance(A));
    }

    @Test
    void chapNhanKhiDoiThuOfflineThiHuyLoiMoi(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));

        DuelEngine.Result accept = h.db.sync(() -> h.engine.accept(h.snap(B), h.offline(A)));

        assertEquals("offline", accept.code());
        assertTrue(h.notifier.saidTo(B, "Đối thủ đã thoát game"));
        assertEquals(0, h.engine.pendingInviteCount());
    }

    @Test
    void chetBoiDoiThuThiThuaVaNhanThuong(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Death(A, B));
        h.tick();

        DuelRow row = h.row(id);
        assertEquals(DuelState.FINISHED, row.state());
        assertTrue(B.equalsIgnoreCase(row.winner()));
        assertEquals(START - 1000 + 1900, h.balance(B), "thuong 1900 = 2000 - 5%");
        assertEquals(START - 1000, h.balance(A), "thua mat cuoc, khong hoan");
        assertTrue(h.notifier.saidTo(A, "đã bị tiêu diệt bởi"));
        assertTrue(h.notifier.saidTo(B, "Chúc mừng bạn đã chiến thắng"));
        assertTrue(h.notifier.hasSound(B, SoundSlot.WIN));
        assertTrue(h.notifier.hasSound(A, SoundSlot.LOSE));
        assertTrue(h.notifier.bars.contains("stop|" + A));
        assertEquals(0, h.engine.activeViews().size());
    }

    @Test
    void chetBoiMobVanTinhThuaNhungTinNhanKhac(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Death(B, null));
        h.tick();

        assertEquals(DuelState.FINISHED, h.row(id).state());
        assertEquals(START - 1000, h.balance(B));
        assertEquals(START - 1000 + 1900, h.balance(A));
        assertTrue(h.notifier.saidTo(B, "khiêu chiến thất bại"), "chet do mob dung mau lose");
        assertFalse(h.notifier.saidTo(B, "bị tiêu diệt bởi"));
    }

    @Test
    void chetBoiNguoiThuBaVanTinhThua(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Death(A, C));
        h.tick();

        assertEquals(DuelState.FINISHED, h.row(id).state());
        assertTrue(h.notifier.saidTo(A, "khiêu chiến thất bại"),
                "bi nguoi thu ba giet van thua, khong hien 'bi tieu diet boi doi thu'");
    }

    @Test
    void thoatGameThiThua(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Quit(B));
        h.tick();

        DuelRow row = h.row(id);
        assertEquals(DuelState.FINISHED, row.state());
        assertEquals(DuelReason.QUIT.name(), row.resultReason());
        assertTrue(h.notifier.saidTo(B, "khiêu chiến thất bại"));
    }

    @Test
    void totemThuaKhiBatVaKhongTinhKhiTat(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.config.duel.loseOnTotemPop = false;
        h.push(new DuelEvent.TotemPop(A));
        h.tick();
        assertEquals(DuelState.ACTIVE, h.row(id).state(), "tat loseOnTotemPop thi khong tinh thua");

        h.config.duel.loseOnTotemPop = true;
        h.push(new DuelEvent.TotemPop(A));
        h.tick();
        DuelRow row = h.row(id);
        assertEquals(DuelState.FINISHED, row.state());
        assertEquals(DuelReason.TOTEM.name(), row.resultReason());
    }

    @Test
    void haiNguoiCungThuaMotTickThiHoa(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Death(A, null));
        h.push(new DuelEvent.Death(B, null));
        h.tick();

        DuelRow row = h.row(id);
        assertEquals(DuelState.DRAW, row.state());
        assertEquals(DuelReason.BOTH_DOWN.name(), row.resultReason());
        assertEquals(START, h.balance(A), "hoa thi hoan du");
        assertEquals(START, h.balance(B));
        assertTrue(h.notifier.saidTo(A, "Hoà!"));
        assertTrue(h.notifier.saidTo(B, "Hoà!"));
        assertTrue(h.notifier.hasSound(A, SoundSlot.DRAW));
    }

    @Test
    void hetGioThiHoaHoanTien(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.clock.advance(h.config.duel.durationMinutes * 60_000L + 1);
        h.tick();

        DuelRow row = h.row(id);
        assertEquals(DuelState.DRAW, row.state());
        assertEquals(DuelReason.TIMEOUT.name(), row.resultReason());
        assertEquals(START, h.balance(A));
        assertEquals(START, h.balance(B));
    }

    @Test
    void doiGamemodeGiuaTranThiHoa(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.push(new DuelEvent.GamemodeChange(B));
        h.tick();

        assertEquals(DuelState.DRAW, h.row(id).state());
        assertEquals(DuelReason.GAMEMODE.name(), h.row(id).resultReason());
        assertEquals(START, h.balance(A));
        assertEquals(START, h.balance(B));
    }

    @Test
    void shutdownKhongTinhThua(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        h.db.sync(() -> {
            h.engine.shutdownNow();
            return null;
        });
        h.push(new DuelEvent.Quit(A));
        h.tick();

        assertEquals(DuelState.ACTIVE, h.row(id).state(), "tat server khong tinh thua");
        assertEquals(START - 1000, h.balance(A));
        assertTrue(h.notifier.bars.contains("stopAll"));
    }

    @Test
    void suKienKhiDangStakingDuocXepHangVaApDungSauDo(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.db.sync(() -> h.repository.insertDuel(A, B, 1000, h.clock.now()));

        h.push(new DuelEvent.Death(B, null));
        h.tick();
        assertEquals(DuelState.STAKING, h.row(id).state(), "chua ACTIVE thi chi xep hang");

        h.db.sync(() -> {
            h.repository.markStake(id, DuelSide.A, 1000);
            h.repository.markStake(id, DuelSide.B, 1000);
            h.repository.activate(id, h.clock.now(), h.clock.now() + 60_000);
            return null;
        });
        h.tick();

        DuelRow row = h.row(id);
        assertEquals(DuelState.FINISHED, row.state(), "su kien cho duoc ap dung sau khi ACTIVE");
        assertTrue(A.equalsIgnoreCase(row.winner()));
    }

    @Test
    void adminHuyTranActiveThiHoaVaAudit(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.openDuel(A, B, 1000);

        DuelEngine.Result result = h.db.sync(() -> h.engine.adminCancel(A, "admin"));

        assertTrue(result.ok());
        assertEquals("ok", result.code());
        assertEquals(DuelState.DRAW, h.row(id).state());
        assertEquals(DuelReason.ADMIN.name(), h.row(id).resultReason());
        assertEquals(START, h.balance(A));
        assertEquals(START, h.balance(B));
        assertTrue(h.audit.has("thachdau_cancel"));
    }

    @Test
    void adminHuyTranStakingThiXepHang(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.db.sync(() -> h.repository.insertDuel(A, B, 1000, h.clock.now()));

        DuelEngine.Result result = h.db.sync(() -> h.engine.adminCancel(A, "admin"));

        assertEquals("queued", result.code());
        assertEquals(id, result.duelId());
        assertEquals(DuelState.STAKING, h.row(id).state());
        assertTrue(h.audit.has("thachdau_cancel_pending"));
    }

    @Test
    void tenKhacHoaThuongLaCungMotNguoi(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);

        DuelEngine.Result self = h.db.sync(() -> h.engine.request(h.snap("Notch"),
                new PlayerSnapshot("NOTCH", true, true, true, true, false), 100));
        assertEquals("self", self.code(), "so sanh ten qua NameKey, khong phan biet hoa thuong");

        boolean threw = false;
        try {
            h.db.sync(() -> h.repository.insertDuel("Notch", "notch", 100, h.clock.now()));
        } catch (Exception e) {
            threw = true;
        }
        assertTrue(threw, "khong tao duoc tran voi chinh minh");

        DuelMoney.Outcome outcome = DuelMoney.applyOnce(
                key -> new DuelRepository.RecoveryLookup(DuelRepository.LookupStatus.FOUND,
                        new DuelRepository.EconomyTransaction("notch", -500, 0, 0), null),
                (player, amount, reason, key, actor) -> true,
                "Notch", -500, DuelKeys.REASON_STAKE, "k", "test");
        assertEquals(DuelMoney.Outcome.ALREADY_DONE, outcome,
                "tra cuu giao dich so sanh ten qua NameKey");
    }

    @Test
    void trongDangChoLoiMoiThiBaoDaCoLoiMoi(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));

        assertEquals("pending_self",
                h.db.sync(() -> h.engine.request(h.snap(A), h.snap(C), 500)).code());
        assertEquals("pending_target",
                h.db.sync(() -> h.engine.request(h.snap(C), h.snap(B), 500)).code());
    }

    @Test
    void rutLoiMoiCuaMinh(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));

        DuelEngine.Result result = h.db.sync(() -> h.engine.cancelOutgoing(h.snap(A)));

        assertTrue(result.ok());
        assertTrue(h.notifier.saidTo(A, "đã rút lời mời"));
        assertTrue(h.notifier.saidTo(B, "đã hết hạn"));
        assertEquals(0, h.engine.pendingInviteCount());

        assertEquals("no_invite",
                h.db.sync(() -> h.engine.cancelOutgoing(h.snap(A))).code());
    }

    @Test
    void chapNhanKhiKhongCoLoiMoi(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        DuelEngine.Result result = h.db.sync(() -> h.engine.accept(h.snap(B), h.snap(A)));
        assertEquals("no_invite", result.code());
        assertTrue(h.notifier.saidTo(B, "không có lời mời thách đấu nào"));
    }

    @Test
    void bThatBaiSauKhiDaTruCuaAThiHoanAVaHuy(@TempDir Path dir) throws Exception {
        com.rankquest.db.DatabaseManager db =
                new com.rankquest.db.DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        repository.registerMigrations();
        db.sync(() -> null);
        com.rankquest.economy.EconomyManager economy =
                new com.rankquest.economy.EconomyManager(db);
        db.sync(() -> {
            economy.addDirect(A, START, "test", "seed:a", "test");
            economy.addDirect(B, START, "test", "seed:b", "test");
            return null;
        });
        // Cong tien gia lap: chi chap nhan tru cua A, tu choi tru cua B.
        PointGateway failing = (player, amount, reason, key, actor) -> {
            if (amount < 0 && NameKey.of(player).equals(NameKey.of(B))) {
                return false;
            }
            return economy.addDirect(player, amount, reason, key, actor).ok();
        };
        TestHarness.MutableClock clock = new TestHarness.MutableClock(TestHarness.START);
        DuelEngine engine = new DuelEngine(repository, failing,
                economy::balanceSyncOnDbThread, ThachDauConfig::new, DuelNotifier.NOOP,
                AuditSink.NOOP, clock::now);
        db.sync(() -> {
            engine.startup();
            return null;
        });
        PlayerSnapshot snapA = new PlayerSnapshot(A, true, true, true, true, false);
        PlayerSnapshot snapB = new PlayerSnapshot(B, true, true, true, true, false);

        db.sync(() -> {
            assertTrue(engine.request(snapA, snapB, 1000).ok());
            DuelEngine.Result accept = engine.accept(snapB, snapA);
            assertEquals("insufficient_target", accept.code());
            return null;
        });

        assertEquals(START, db.sync(() -> economy.balanceSyncOnDbThread(A)), "A phai duoc hoan");
        assertEquals(START, db.sync(() -> economy.balanceSyncOnDbThread(B)));
        DuelRow row = db.sync(() -> repository.recentDuels(1).get(0));
        assertEquals(DuelState.CANCELLED, row.state());
        assertEquals(1000L, row.refundA(), "ghi nhan da hoan A");
        assertEquals(0L, row.refundB());
    }

    @Test
    void guiLoiMoiKiemTraGamemodeVaPvpCuaCaHai(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        PlayerSnapshot creative = new PlayerSnapshot(B, true, true, false, true, false);
        assertEquals("gamemode",
                h.db.sync(() -> h.engine.request(h.snap(A), creative, 500)).code(),
                "nguoi bi thach o creative thi tu choi");
        PlayerSnapshot spectatorA = new PlayerSnapshot(A, true, true, false, true, false);
        assertEquals("gamemode",
                h.db.sync(() -> h.engine.request(spectatorA, h.snap(B), 500)).code());
        PlayerSnapshot noPvp = new PlayerSnapshot(B, true, false, true, true, false);
        assertEquals("pvp",
                h.db.sync(() -> h.engine.request(h.snap(A), noPvp, 500)).code(),
                "PvP cua level nguoi bi thach phai bat");
        PlayerSnapshot noPvpA = new PlayerSnapshot(A, true, false, true, true, false);
        assertEquals("pvp", h.db.sync(() -> h.engine.request(noPvpA, h.snap(B), 500)).code());
        assertEquals(0, h.engine.pendingInviteCount());
    }

    @Test
    void vuotGioiHanIntThiTuChoiTuDau(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.setBalance(A, 2_000_000_000);
        h.config.duel.maxAmount = 1_500_000_000L;

        DuelEngine.Result result = h.db.sync(
                () -> h.engine.request(h.snap(A), h.snap(B), 1_500_000_000L));

        assertEquals("amount", result.code(), "pool vuot Integer.MAX_VALUE phai bi chan");
        assertEquals(0, h.engine.pendingInviteCount());
    }

    @Test
    void tickThuLaiTraThuongConDo(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.db.sync(() -> {
            long duelId = h.repository.insertDuel(A, B, 1000, h.clock.now());
            h.economy.addDirect(A, -1000, DuelKeys.REASON_STAKE,
                    DuelKeys.stake(duelId, A), "test");
            h.repository.markStake(duelId, DuelSide.A, 1000);
            h.economy.addDirect(B, -1000, DuelKeys.REASON_STAKE,
                    DuelKeys.stake(duelId, B), "test");
            h.repository.markStake(duelId, DuelSide.B, 1000);
            h.repository.activate(duelId, h.clock.now(), h.clock.now() + 60_000);
            h.repository.finish(duelId, A, B, DuelReason.KILLED_BY_OPPONENT.name(), 100, 1900,
                    h.clock.now());
            return duelId;
        });
        assertEquals(START - 1000, h.balance(A), "chua tra thuong");

        h.db.sync(() -> {
            h.engine.startup();
            return null;
        });
        h.tick();

        assertEquals(START - 1000 + 1900, h.balance(A), "tick phai tra not thuong");
        assertEquals(1900L, h.row(id).prizePaid());

        h.tick();
        assertEquals(START - 1000 + 1900, h.balance(A), "tick sau khong tra hai lan");
    }

    @Test
    void tickHoanNotTienChuaHoanSauKhiHoa(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        long id = h.db.sync(() -> {
            long duelId = h.repository.insertDuel(A, B, 1000, h.clock.now());
            h.economy.addDirect(A, -1000, DuelKeys.REASON_STAKE,
                    DuelKeys.stake(duelId, A), "test");
            h.repository.markStake(duelId, DuelSide.A, 1000);
            h.economy.addDirect(B, -1000, DuelKeys.REASON_STAKE,
                    DuelKeys.stake(duelId, B), "test");
            h.repository.markStake(duelId, DuelSide.B, 1000);
            h.repository.activate(duelId, h.clock.now(), h.clock.now() + 60_000);
            h.repository.markDraw(duelId, DuelReason.ADMIN.name(), h.clock.now());
            return duelId;
        });
        assertEquals(START - 1000, h.balance(A));

        h.db.sync(() -> {
            h.engine.startup();
            return null;
        });
        h.tick();

        assertEquals(START, h.balance(A), "hoan not khi phat hien con do");
        assertEquals(START, h.balance(B));
        assertEquals(1000L, h.row(id).refundA());
        assertEquals(1000L, h.row(id).refundB());
    }

    @Test
    void lenhNguoiChoiKiemTraModuleBat(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500));
        h.db.sync(() -> {
            h.engine.setOpen(false, "admin");
            return null;
        });

        assertEquals("closed", h.db.sync(() -> h.engine.reject(h.snap(B))).code());
        assertEquals("closed", h.db.sync(() -> h.engine.cancelOutgoing(h.snap(A))).code());
        assertEquals("closed", h.db.sync(() -> h.engine.accept(h.snap(B), h.snap(A))).code());
        assertTrue(h.notifier.saidTo(B, "đang khởi động hoặc đang đóng"));
    }

    @Test
    void broadcastKetQuaCoAmThanhRieng(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.config.duel.broadcastResult = true;
        h.config.sounds.broadcast = new SoundSpec("minecraft:block.note_block.bell", 1.0f, 1.0f);
        h.openDuel(A, B, 1000);

        h.push(new DuelEvent.Death(B, A));
        h.tick();

        assertFalse(h.notifier.broadcasts.isEmpty(), "bat broadcastResult phai co dong thong bao");
        assertEquals(1, h.notifier.broadcastSounds.size());
        assertEquals(SoundSlot.BROADCAST, h.notifier.broadcastSounds.get(0));
    }

    @Test
    void migrationLoiThiModuleDongVaBaoAdmin(@TempDir Path dir) throws Exception {
        com.rankquest.db.DatabaseManager db =
                new com.rankquest.db.DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        db.registerModuleMigrations(DuelRepository.MODULE_ID,
                java.util.List.<String[]>of(new String[]{"CREATE TABLE thachdau_duels("}));
        db.sync(() -> null);
        TestHarness.RecordingNotifier notifier = new TestHarness.RecordingNotifier();
        TestHarness.RecordingAudit audit = new TestHarness.RecordingAudit();
        DuelEngine engine = new DuelEngine(repository,
                (player, amount, reason, key, actor) -> true,
                player -> 0, ThachDauConfig::new, notifier, audit, () -> 0L);

        db.sync(() -> {
            engine.startup();
            return null;
        });

        assertFalse(engine.isOpen(), "migration loi -> module DONG");
        assertFalse(notifier.alerts.isEmpty(), "phai bao admin online");
        assertTrue(audit.has("thachdau_startup"));
    }

    @Test
    void tatNhanLoiMoiBangLenhAdminVaConfig(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.db.sync(() -> {
            h.engine.setOpen(false, "admin");
            return null;
        });
        assertEquals("closed", h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500)).code(),
                "da tat thi khong nhan loi moi");

        h.db.sync(() -> {
            h.engine.setOpen(true, "admin");
            return null;
        });
        h.config.enabled = false;
        assertEquals("disabled", h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500)).code(),
                "config.enabled=false luon thang");
        h.config.enabled = true;
        assertTrue(h.db.sync(() -> h.engine.request(h.snap(A), h.snap(B), 500)).ok());
    }

    @Test
    void soDuKhongDuThiNutChapNhanKhongCoClickEvent(@TempDir Path dir) throws Exception {
        TestHarness h = harness(dir);
        h.setBalance(C, 10);
        h.db.sync(() -> h.engine.request(h.snap(A), h.snap(C), 500));
        assertEquals(1, h.notifier.invites.size());
        assertNotNull(h.notifier.invites.get(0));
        assertEquals(Boolean.FALSE, h.notifier.canAcceptFlags.get(0));
    }
}
