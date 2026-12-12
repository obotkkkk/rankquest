package com.rankquest;

import com.rankquest.api.RankQuestAPI;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** /me lay dong "rank dang dung" tu module rank qua API. */
class RankLineTest {

    @Test
    void macDinhKhongCoRank() {
        RankQuestAPI.setRankLineProvider(null);
        assertNull(RankQuestAPI.rankLine("Jok"), "chua co provider -> null");
    }

    @Test
    void providerTraVeDongRank() {
        RankQuestAPI.setRankLineProvider(name -> name.equalsIgnoreCase("jok")
                ? "§6§l✦ Thần Linh #X ✦§r §8(r160)" : null);
        assertEquals("§6§l✦ Thần Linh #X ✦§r §8(r160)", RankQuestAPI.rankLine("Jok"));
        assertNull(RankQuestAPI.rankLine("NguoiKhac"));
        RankQuestAPI.setRankLineProvider(null);
    }

    @Test
    void providerLoiThiTraNull() {
        RankQuestAPI.setRankLineProvider(name -> {
            throw new IllegalStateException("boom");
        });
        assertNull(RankQuestAPI.rankLine("Jok"), "provider loi -> null, khong crash lenh");
        RankQuestAPI.setRankLineProvider(null);
    }
}
