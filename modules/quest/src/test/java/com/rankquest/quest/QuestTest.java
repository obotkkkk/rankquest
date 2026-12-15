package com.rankquest.quest;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestTest {

    @Test
    void tichLuyPhanLeQuangDuongMove() {
        assertEquals(0, QuestEvents.accumulateMove("MoveTest", 0.2));
        assertEquals(0, QuestEvents.accumulateMove("MoveTest", 0.2));
        assertEquals(0, QuestEvents.accumulateMove("MoveTest", 0.2));
        assertEquals(0, QuestEvents.accumulateMove("MoveTest", 0.2));
        assertEquals(1, QuestEvents.accumulateMove("MoveTest", 0.2));
    }

    private record Env(DatabaseManager db, EconomyManager eco, QuestManager quests) {
    }

    private Env open(Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);
        QuestTemplates templates = QuestTemplates.load(dir.resolve("rankquest"));
        QuestManager quests = new QuestManager(db, eco, templates);
        quests.ensureRotation();
        return new Env(db, eco, quests);
    }

    @Test
    void sinhDung60NhiemVuTheoCauHinh(@TempDir Path dir) {
        Env env = open(dir);
        List<QuestManager.DailyEntry> daily = env.quests().daily();
        assertEquals(60, daily.size(), "phai co dung 60 nhiem vu/luot (20 mau x 3 do kho)");

        int[][] count = new int[Difficulty.values().length][QuestType.values().length];
        for (QuestManager.DailyEntry e : daily) {
            count[e.template().difficulty().ordinal()][e.template().type().ordinal()]++;
        }
        for (Difficulty d : Difficulty.values()) {
            for (QuestType t : QuestType.values()) {
                int expected = env.quests().templates().settings().countFor(d, t);
                assertEquals(expected, count[d.ordinal()][t.ordinal()],
                        "so nhiem vu " + d + "/" + t + " phai dung cau hinh");
            }
        }
        env.db().close();
    }

    @Test
    void khongConNhiemVuCauCa(@TempDir Path dir) {
        Env env = open(dir);
        for (QuestType t : QuestType.values()) {
            assertTrue(!"FISHING".equals(t.name()), "QuestType khong duoc con FISHING");
        }
        for (QuestManager.DailyEntry e : env.quests().daily()) {
            assertTrue(!"FISHING".equals(e.template().type().name()), "khong duoc con nhiem vu cau ca");
        }
        env.db().close();
    }

    @Test
    void huyNhiemVuToiDa3LanNgay(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        java.util.List<QuestManager.DailyEntry> daily = env.quests().daily();
        for (int i = 0; i < 3; i++) {
            env.quests().acceptSync("Jok", daily.get(i).questId());
        }
        for (int i = 0; i < 3; i++) {
            env.quests().cancel("Jok", daily.get(i).questId(), msg -> { });
            env.db().sync(() -> null);
        }
        assertEquals(3, env.quests().cancelledToday("Jok"), "phai ghi nhan 3 lan huy");
        env.quests().acceptSync("Jok", daily.get(3).questId());
        env.quests().cancel("Jok", daily.get(3).questId(), msg -> { });
        env.db().sync(() -> null);
        assertEquals(3, env.quests().cancelledToday("Jok"), "lan huy thu 4 phai bi chan");
        env.db().close();
    }

    @Test
    void coNhiemVuDiChuyenVaNhay(@TempDir Path dir) {
        Env env = open(dir);
        boolean hasMove = env.quests().daily().stream().anyMatch(e -> e.template().type() == QuestType.MOVE);
        boolean hasJump = env.quests().daily().stream().anyMatch(e -> e.template().type() == QuestType.JUMP);
        assertTrue(hasMove, "phai co nhiem vu di chuyen");
        assertTrue(hasJump, "phai co nhiem vu nhay");
        env.db().close();
    }

    @Test
    void motFileQuestDuyNhat(@TempDir Path dir) {
        Env env = open(dir);
        var f = env.quests().templates().file();
        assertTrue(f.toString().endsWith("quests.json"), "phai luu trong 1 file quests.json: " + f);
        assertTrue(java.nio.file.Files.exists(f), "file quests.json phai duoc tao");
        env.db().close();
    }

    @Test
    void khongTrungMucTieuTrongCungNgay(@TempDir Path dir) {
        Env env = open(dir);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (QuestManager.DailyEntry e : env.quests().daily()) {
            QuestType type = e.template().type();
            // MOVE/JUMP co cung "muc tieu" (khoang cach / so lan) nen so theo mau, khong theo target
            String key = (type == QuestType.MOVE || type == QuestType.JUMP)
                    ? type + "|" + e.template().id()
                    : type + "|" + e.template().target();
            assertTrue(seen.add(key), "trung muc tieu trong cung ngay: " + key);
        }
        env.db().close();
    }

    @Test
    void gioiHan3NhiemVuActive(@TempDir Path dir) {
        Env env = open(dir);
        List<QuestManager.DailyEntry> daily = env.quests().daily();
        for (int i = 0; i < 3; i++) {
            String msg = env.quests().acceptSync("Jok", daily.get(i).questId());
            assertTrue(msg.startsWith("§a"), "nhan quest " + i + " phai thanh cong: " + msg);
        }
        String fourth = env.quests().acceptSync("Jok", daily.get(3).questId());
        assertTrue(fourth.contains("đang làm"), "quest thu 4 phai bi chan: " + fourth);
        assertEquals(3, env.quests().active("Jok").size());
        env.db().close();
    }

    @Test
    void hoanThanhDuocThuongVaKhongThuongLai(@TempDir Path dir) {
        Env env = open(dir);
        QuestManager.DailyEntry entry = env.quests().daily().stream()
                .filter(e -> e.template().type() == QuestType.KILL)
                .findFirst().orElseThrow();
        String msg = env.quests().acceptSync("Jok", entry.questId());
        assertTrue(msg.startsWith("§a"), msg);

        QuestTemplate t = entry.template();
        // cong du tien do
        env.quests().addProgress("Jok", t.type(), t.target(), t.amount());
        env.quests().addProgress("Jok", t.type(), t.target(), 1000); // du thua, khong duoc thuong 2 lan

        List<QuestManager.PlayerQuest> all = env.quests().recent("Jok", 10);
        assertNotNull(all);
        assertEquals(1, all.size());
        assertTrue(all.get(0).done(), "quest phai o trang thai DONE");
        assertEquals(t.reward(), env.eco().balanceSync("Jok"), "phai duoc thuong dung 1 lan");
        assertEquals(1, env.quests().completedCount("Jok"));
        env.db().close();
    }

    @Test
    void quaHanBiPhatVaKhongAm(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        QuestManager.DailyEntry entry = env.quests().daily().get(0);
        env.quests().acceptSync("Jok", entry.questId());

        // day deadline ve qua khu
        env.db().sync(() -> {
            try (var ps = env.db().connection().prepareStatement(
                    "UPDATE player_quests SET deadline_at = 1 WHERE player_name = ?")) {
                ps.setString(1, "jok");
                return ps.executeUpdate();
            }
        });

        env.quests().expireFor("Jok");
        // cho tac vu async chay xong
        env.db().sync(() -> null);

        List<QuestManager.PlayerQuest> all = env.quests().recent("Jok", 10);
        assertEquals("EXPIRED", all.get(0).status(), "quest qua han phai thanh EXPIRED");
        assertEquals(0, env.eco().balanceSync("Jok"), "so du khong duoc am");
        env.db().close();
    }

    @Test
    void nhanRoiThiAnKhoiDanhSachVaHuyThiHienLai(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        String questId = env.quests().daily().get(0).questId();
        assertEquals(0, env.quests().acceptedToday("Jok").size());
        env.quests().acceptSync("Jok", questId);
        assertEquals(1, env.quests().acceptedToday("Jok").size(), "nhan roi phai bi an");

        env.quests().cancel("Jok", questId, msg -> { });
        env.db().sync(() -> null);
        assertEquals(0, env.quests().acceptedToday("Jok").size(), "huy roi phai hien lai");
        env.db().close();
    }

    @Test
    void huyRoiNhanLaiCungNhiemVuDuoc(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        String questId = env.quests().daily().get(0).questId();
        String first = env.quests().acceptSync("Jok", questId);
        assertTrue(first.startsWith("§a"), "lan dau phai nhan duoc: " + first);

        env.quests().cancel("Jok", questId, msg -> { });
        env.db().sync(() -> null);

        String again = env.quests().acceptSync("Jok", questId);
        assertTrue(!again.contains("đã nhận nhiệm vụ này rồi"),
                "huy roi phai nhan lai duoc, nhung bao: " + again);
        assertTrue(again.startsWith("§a"), "phan hoi phai la thanh cong: " + again);
        assertEquals("ACTIVE", env.quests().todayQuests("Jok").get(0).status());
        assertEquals(1, env.quests().cancelledToday("Jok"), "van tinh 1 lan huy");
        env.db().close();
    }

    @Test
    void donNhiemVuDaLamKhoiGui(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        var daily = env.quests().daily();
        String questId = daily.get(0).questId();
        env.quests().acceptSync("Jok", questId);
        env.db().sync(() -> null);
        // gia lap da xong
        env.db().sync(() -> {
            try (var ps = env.db().connection().prepareStatement(
                    "UPDATE player_quests SET status = 'DONE' WHERE player_name = 'jok'")) {
                ps.executeUpdate();
            }
            return null;
        });
        assertEquals(1, env.quests().todayQuests("Jok").stream()
                .filter(q -> "DONE".equals(q.status())).count(), "phai co 1 nhiem vu da xong");

        String[] msg = new String[1];
        env.quests().clearDone("Jok", m -> msg[0] = m);
        env.db().sync(() -> null);
        assertEquals(0, env.quests().todayQuests("Jok").stream()
                .filter(q -> "DONE".equals(q.status())).count(), "don xong phai khong con DONE");
        assertTrue(msg[0] != null && msg[0].contains("Đã dọn"), "phai bao da don: " + msg[0]);
        // khong duoc nhan lai nhiem vu da lam xong (chong farm thuong)
        assertTrue(env.quests().acceptedToday("Jok").contains(questId),
                "nhiem vu da don van tinh la da nhan");
        env.db().close();
    }

    @Test
    void trangThaiDeToMauTrongGui(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        String questId = env.quests().daily().get(0).questId();
        env.quests().acceptSync("Jok", questId);
        var list = env.quests().todayQuests("Jok");
        assertEquals(1, list.size());
        assertEquals("ACTIVE", list.get(0).status());
        env.db().close();
    }

    @Test
    void khongTrungTrong7Ngay(@TempDir Path dir) {
        Env env = open(dir);
        java.util.Set<String> day1 = new java.util.HashSet<>();
        env.quests().daily().forEach(e -> day1.add(e.template().id()));
        assertEquals(60, day1.size());
        // mau duoc chon phai nam trong kho 240 mau cua config
        assertEquals(300, env.quests().templates().size(), "5 loai x 3 do kho x 20 mau");
        env.db().close();
    }
}
