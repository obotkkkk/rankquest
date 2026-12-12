package com.rankquest.top;

import com.rankquest.api.Perks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class TopTest {

    @Test
    void rutGonSo() {
        assertEquals("0", TopFormat.shortNumber(0));
        assertEquals("999", TopFormat.shortNumber(999));
        assertEquals("1k", TopFormat.shortNumber(1000));
        assertEquals("1.2k", TopFormat.shortNumber(1234));
        assertEquals("15k", TopFormat.shortNumber(15000));
        assertEquals("1.5M", TopFormat.shortNumber(1_500_000));
        assertEquals("2.5B", TopFormat.shortNumber(2_500_000_000L));
    }

    @Test
    void moiBangCo3BacDungTenVaPerk() {
        assertEquals("Tỷ Phú", TopRanks.spec("point", 1).display());
        assertEquals("Triệu Phú", TopRanks.spec("point", 2).display());
        assertEquals("Đại Gia", TopRanks.spec("point", 3).display());

        assertEquals("Tử Thần", TopRanks.spec("kill", 1).display());
        assertEquals("Sát Thủ", TopRanks.spec("kill", 2).display());
        assertEquals("Lính Mới", TopRanks.spec("kill", 3).display());

        assertEquals("Vua Mỏ", TopRanks.spec("mine", 1).display());
        assertEquals("Thợ Mỏ", TopRanks.spec("mine", 2).display());
        assertEquals("Thợ Học Việc", TopRanks.spec("mine", 3).display());

        assertNull(TopRanks.spec("point", 4), "chi top 1..3");
        assertNull(TopRanks.spec("khong_co", 1));

        Perks p1 = TopRanks.spec("point", 1).perks();
        assertEquals(3, p1.questSlots());
        assertEquals(3, p1.cancelPerDay());
        assertEquals(20, p1.rewardBonusPct());

        Perks p2 = TopRanks.spec("kill", 2).perks();
        assertEquals(2, p2.questSlots());
        assertEquals(2, p2.cancelPerDay());
        assertEquals(10, p2.rewardBonusPct());

        Perks p3 = TopRanks.spec("mine", 3).perks();
        assertEquals(1, p3.questSlots());
        assertEquals(1, p3.cancelPerDay());
        assertEquals(5, p3.rewardBonusPct());
    }

    @Test
    void idVaThuongNgay() {
        assertEquals("top:point:1", TopRanks.spec("point", 1).id());
        assertEquals("top:kill:3", TopRanks.spec("kill", 3).id());
        assertNotNull(TopRanks.byId("top:mine:2"));
        assertNull(TopRanks.byId("r001"));

        assertEquals(3, TopRanks.DAILY_POINTS.length);
        assertEquals(5000, TopRanks.DAILY_POINTS[0]);
        assertEquals(3000, TopRanks.DAILY_POINTS[1]);
        assertEquals(2000, TopRanks.DAILY_POINTS[2]);
    }

    @Test
    void tenRankCoMaChayChu() {
        for (String category : new String[]{"point", "kill", "mine"}) {
            for (int pos = 1; pos <= 3; pos++) {
                String prefix = TopRanks.spec(category, pos).prefix();
                assertNotNull(prefix);
                org.junit.jupiter.api.Assertions.assertTrue(prefix.contains("§"),
                        "prefix phai co ma mau: " + prefix);
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(
                TopRanks.spec("point", 1).prefix().startsWith("§6§l["),
                "prefix dang [Ten]: " + TopRanks.spec("point", 1).prefix());
        org.junit.jupiter.api.Assertions.assertTrue(
                TopRanks.spec("point", 1).prefix().endsWith("§r"),
                "prefix phai reset mau cuoi: " + TopRanks.spec("point", 1).prefix());
    }
}
