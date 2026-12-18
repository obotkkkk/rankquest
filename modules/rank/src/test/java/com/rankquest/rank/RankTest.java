package com.rankquest.rank;

import com.rankquest.api.Perks;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RankTest {

    private record Env(DatabaseManager db, EconomyManager eco, RankStore store, RankManager ranks) {
    }

    private Env open(Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager eco = new EconomyManager(db);
        RankStore store = new RankStore(dir.resolve("rankquest"));
        store.reload();
        return new Env(db, eco, store, new RankManager(db, eco, store));
    }

    @Test
    void co160RankVaCoPerk(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        assertEquals(260, env.store().size(), "260 rank mac dinh (160 nhom + 100 nickname)");
        assertTrue(env.store().byId("r001").price() >= 1000, "rank re nhat phai tu 1000 Point");
        assertTrue(env.store().byId("r161") != null, "phai co rank nickname dai gia");
        RankDef first = env.store().byId("r001");
        RankDef last = env.store().byId("r160");
        assertTrue(first != null && last != null);
        assertTrue(last.price() > first.price(), "rank cao phai dat hon");
        // rank dat nhat phai co perk cao nhat (thang tien theo gia, khong bi "gia cao ma it perk")
        var dearest = env.store().all().stream()
                .max(java.util.Comparator.comparingInt(RankDef::price)).orElseThrow();
        var cheapest = env.store().all().stream()
                .min(java.util.Comparator.comparingInt(RankDef::price)).orElseThrow();
        assertTrue(dearest.perks().rewardBonusPct() > cheapest.perks().rewardBonusPct(),
                "rank dat hon phai +% thuong nhieu hon");
        assertTrue(dearest.perks().questSlots() >= cheapest.perks().questSlots());
        assertTrue(dearest.perks().rewardBonusPct() <= 50, "toi da +50%");
        assertTrue(dearest.perks().questSlots() <= 5, "toi da +5 slot");
        env.db().close();
    }

    @Test
    void muaThanhCongTruPointVaKichHoat(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef rank = env.store().byId("r001");
        env.eco().addSync("Jok", rank.price() + 500, "test", null, "test");

        String[] msg = new String[1];
        env.ranks().purchase("Jok", "r001", m -> msg[0] = m);
        env.db().sync(() -> null);

        assertTrue(msg[0].startsWith("§a✔ Mua thành công"), "thong bao phai bao thanh cong: " + msg[0]);
        assertTrue(env.ranks().owns("Jok", "r001"));
        assertEquals(500, env.eco().balanceSync("Jok"), "phai tru dung gia");
        assertEquals("r001", env.ranks().activeRankId("Jok"), "rank vua mua thanh rank dang dung");
        env.db().close();
    }

    @Test
    void thieuPointThiBaoThieuVaLuuSoDu(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef rank = env.store().byId("r001");
        env.eco().addSync("Jok", rank.price() - 100, "test", null, "test");

        String[] msg = new String[1];
        env.ranks().purchase("Jok", "r001", m -> msg[0] = m);
        env.db().sync(() -> null);

        assertTrue(msg[0].contains("Không đủ Point"), "phai bao thieu Point: " + msg[0]);
        assertTrue(msg[0].contains("thiếu"), "phai noi ro thieu bao nhieu: " + msg[0]);
        assertFalse(env.ranks().owns("Jok", "r001"));
        assertEquals(rank.price() - 100, env.eco().balanceSync("Jok"), "khong duoc tru Point");
        env.db().close();
    }

    @Test
    void muaTrungThiBaoDaSoHuu(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef rank = env.store().byId("r001");
        env.eco().addSync("Jok", rank.price() * 2, "test", null, "test");
        env.ranks().purchase("Jok", "r001", m -> { });
        env.db().sync(() -> null);

        String[] msg = new String[1];
        env.ranks().purchase("Jok", "r001", m -> msg[0] = m);
        env.db().sync(() -> null);

        assertTrue(msg[0].contains("đã sở hữu"), "phai bao da so huu: " + msg[0]);
        assertEquals(rank.price(), env.eco().balanceSync("Jok"), "khong tru them lan 2");
        env.db().close();
    }

    @Test
    void rankIdSaiHoacBiTatDeuBao(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        env.eco().addSync("Jok", 100000, "test", null, "test");

        String[] msg = new String[1];
        env.ranks().purchase("Jok", "khong_ton_tai", m -> msg[0] = m);
        env.db().sync(() -> null);
        assertTrue(msg[0].contains("không có rank id"), msg[0]);
        assertEquals(100000, env.eco().balanceSync("Jok"));
        env.db().close();
    }

    @Test
    void muaRoiDoiRankKhongMatRankCu(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef r1 = env.store().byId("r001");
        RankDef r2 = env.store().byId("r002");
        env.eco().addSync("Jok", r1.price() + r2.price() + 100, "test", null, "test");

        env.ranks().purchase("Jok", "r001", m -> { });
        env.db().sync(() -> null);
        env.ranks().purchase("Jok", "r002", m -> { });
        env.db().sync(() -> null);
        env.ranks().setActive("Jok", "r001", m -> { });
        env.db().sync(() -> null);

        assertEquals(2, env.ranks().owned("Jok").size(), "phai giu ca 2 rank");
        assertEquals("r001", env.ranks().activeRankId("Jok"));
        env.db().close();
    }

    @Test
    void co8VeVaLuuVaoConfig(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        TicketStore tickets = new TicketStore(dir.resolve("rankquest"));
        assertEquals(8, tickets.enabled().size(), "phai co 8 loai ve mac dinh");
        TicketDef last = tickets.byId("ve_dai_cao_thu");
        assertTrue(last != null);
        assertEquals(5, last.perks().questSlots());
        assertEquals(50, last.perks().rewardBonusPct());
        assertTrue(last.price() > env.store().byId("r160").price() || last.price() > 1_000_000,
                "ve VIP phai dat");
        assertTrue(java.nio.file.Files.exists(tickets.file()), "phai ghi tickets.json vao config");
        env.db().close();
    }

    @Test
    void taoRankTuVeCoChiSoRiengVaLuuKho(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        TicketStore tickets = new TicketStore(dir.resolve("rankquest"));
        RankManager mgr = new RankManager(env.db(), env.eco(), env.store(), tickets);
        TicketDef ve = tickets.byId("ve_kim_cuong");

        // chua co ve -> bao thieu
        String none = mgr.createCustomRankFromTicket("Jok", "ve_kim_cuong", "Jok Pro");
        assertTrue(none.contains("không có"), "phai bao thieu ve: " + none);

        // cap ve -> tao duoc
        env.db().sync(() -> {
            try (var ps = env.db().connection().prepareStatement(
                    "INSERT INTO player_tickets(player_name, ticket_id, amount) VALUES ('jok', 've_kim_cuong', 1)")) {
                return ps.executeUpdate();
            }
        });
        String ok = mgr.createCustomRankFromTicket("Jok", "ve_kim_cuong", "Jok Pro");
        assertTrue(ok.startsWith("§a✔"), "phai tao duoc: " + ok);

        assertEquals(1, mgr.owned("Jok").size(), "rank tu tao phai vao kho rank");
        assertTrue(mgr.activeRankId("Jok").startsWith("custom:"));
        assertEquals(ve.questSlots(), mgr.perksFor("Jok").questSlots(), "chi so lay tu ve");
        assertEquals(ve.rewardBonusPct(), mgr.perksFor("Jok").rewardBonusPct());
        assertTrue(mgr.activePrefix("Jok").contains("Jok Pro"), "prefix phai co ten tu dat");

        // ve da bi tru
        env.db().sync(() -> {
            try (var ps = env.db().connection().prepareStatement(
                    "SELECT amount FROM player_tickets WHERE player_name='jok' AND ticket_id='ve_kim_cuong'")) {
                var rs = ps.executeQuery();
                return rs.next() ? rs.getInt(1) : -1;
            }
        });
        assertEquals(0, mgr.ticketsOwned("Jok", "ve_kim_cuong"), "phai tru 1 ve");
        env.db().close();
    }

    @Test
    void tenRankSaiThiKhongTruVe(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        TicketStore tickets = new TicketStore(dir.resolve("rankquest"));
        RankManager mgr = new RankManager(env.db(), env.eco(), env.store(), tickets);
        env.db().sync(() -> {
            try (var ps = env.db().connection().prepareStatement(
                    "INSERT INTO player_tickets(player_name, ticket_id, amount) VALUES ('jok', 've_dong', 1)")) {
                return ps.executeUpdate();
            }
        });
        String bad = mgr.createCustomRankFromTicket("Jok", "ve_dong", "a");
        assertTrue(bad.contains("2"), "phai bao ten qua ngan: " + bad);
        assertEquals(1, mgr.ticketsOwned("Jok", "ve_dong"), "ten sai thi giu ve");
        env.db().close();
    }

    @Test
    void perksForTrongThreadDbKhongTreo(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef rank = env.store().byId("r001");
        env.eco().addSync("Jok", rank.price(), "test", null, "test");
        env.ranks().purchase("Jok", "r001", m -> { });
        env.db().sync(() -> null);

        // Dung y het loi that: perksFor() bi goi tu trong thread DB (luc accept quest)
        Perks perks = env.db().sync(() -> env.ranks().perksFor("Jok"));
        assertTrue(perks != null);
        // lan 2 (da co cache) van nhanh va dung
        assertEquals(rank.perks().questSlots(), env.ranks().perksFor("Jok").questSlots());
        env.db().close();
    }

    @Test
    void prefixKhongCoRankKhongNoNPE(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        // nguoi chua co rank: activePrefix() phai null va goi lai nhieu lan khong nem loi (cache "")
        org.junit.jupiter.api.Assertions.assertNull(env.ranks().activePrefix("ChuaCoRank"));
        org.junit.jupiter.api.Assertions.assertNull(env.ranks().activePrefix("ChuaCoRank"));
        assertEquals("", env.ranks().displayPrefix("ChuaCoRank"), "khong co rank -> prefix rong");
        env.db().close();
    }

    @Test
    void doiRankTopVaRankThuong(@TempDir Path dir) throws Exception {
        Env env = open(dir);
        RankDef r1 = env.store().byId("r001");
        env.eco().addSync("Jok", r1.price(), "test", null, "test");

        // co rank thuong dang dung
        env.ranks().purchase("Jok", "r001", m -> { });
        env.db().sync(() -> null);
        assertEquals("r001", env.ranks().activeRankId("Jok"));

        // duoc cap rank top (vd. top 1 dao) -> chi tu dat khi chua chon rank khac
        env.ranks().grantTopRank("Jok", "top:mine:1", "Nghiện Cao Niên", "§3§lNghiện CN",
                new Perks(3, 2, 20));
        assertEquals("r001", env.ranks().activeRankId("Jok"), "khong cuop rank nguoi choi da chon");
        assertTrue(env.ranks().owns("Jok", "top:mine:1"), "rank top phai vao kho");

        // doi sang rank top duoc (truoc day NPE)
        String[] msg = new String[1];
        env.ranks().setActive("Jok", "top:mine:1", m -> msg[0] = m);
        env.db().sync(() -> null);
        assertTrue(msg[0].startsWith("§aĐã chọn rank"), "thong bao doi rank top: " + msg[0]);
        assertEquals("top:mine:1", env.ranks().activeRankId("Jok"));
        assertEquals(3, env.ranks().perksFor("Jok").questSlots());

        // doi lai ve rank thuong cung duoc
        env.ranks().setActive("Jok", "r001", m -> { });
        env.db().sync(() -> null);
        assertEquals("r001", env.ranks().activeRankId("Jok"));

        // mat top -> rank top bi thu, dang dung thi tra ve rank mua
        env.ranks().setActive("Jok", "top:mine:1", m -> { });
        env.db().sync(() -> null);
        env.ranks().revokeTopRank("Jok", "top:mine:1");
        env.db().sync(() -> null);
        assertFalse(env.ranks().owns("Jok", "top:mine:1"), "mat top phai mat rank");
        assertEquals("r001", env.ranks().activeRankId("Jok"), "tu tra ve rank da mua");
        env.db().close();
    }

    @Test
    void customRankTrailingIconResetsColorFromPlayerText() {
        TicketDef def = new TicketDef("vip-test", "Vé VIP", "VIP", 1000, "d", "❖",
                3, 2, 20, 16, true, 1);
        String prefix = def.prefixFor("§cRank§lCuaToi");

        // Ky hieu cuoi phai duoc reset + to mau mac dinh cua ve, khong keo mau tu ten rank
        assertTrue(prefix.endsWith("§r§d§l ❖§r"), "ky hieu cuoi phai reset mau: " + prefix);
        assertTrue(prefix.contains("§cRank§lCuaToi§r"), "ten rank cua nguoi choi giu nguyen: " + prefix);
        assertTrue(prefix.startsWith("§d§l❖ "), "ky hieu dau giu mau mac dinh: " + prefix);
    }
}
