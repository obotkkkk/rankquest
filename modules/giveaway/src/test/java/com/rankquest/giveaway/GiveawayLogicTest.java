package com.rankquest.giveaway;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Test logic giveaway (thuần túy). */
class GiveawayLogicTest {

    @Test void pickWinnersRandomFromParticipants() {
        List<String> joined = List.of("a", "b", "c", "d", "e");
        List<String> winners = GiveawayLogic.pickWinners(joined, 2, new Random(1));
        assertEquals(2, winners.size());
        // không trùng
        assertNotEquals(winners.get(0), winners.get(1));
        // đều nằm trong danh sách tham gia
        for (String w : winners) {
            assertTrue(joined.contains(w));
        }
    }

    @Test void zeroWinnersMeansAllParticipants() {
        List<String> joined = List.of("a", "b", "c");
        assertEquals(3, GiveawayLogic.pickWinners(joined, 0, new Random(1)).size());
        // nhiều hơn số người tham gia -> tất cả
        assertEquals(3, GiveawayLogic.pickWinners(joined, 10, new Random(1)).size());
        // không ai tham gia -> rỗng (hoàn thưởng, không crash)
        assertTrue(GiveawayLogic.pickWinners(List.of(), 3, new Random(1)).isEmpty());
    }

    @Test void itemSplitNeverDuplicates() {
        // 64 item chia 3 người: 22/21/21 = 64 (không mất, không nhân bản; đơn vị dư +1 cho đầu)
        assertEquals(22, GiveawayLogic.shareCount(64, 3, 0));
        assertEquals(21, GiveawayLogic.shareCount(64, 3, 1));
        assertEquals(21, GiveawayLogic.shareCount(64, 3, 2));
        assertEquals(64, GiveawayLogic.shareCount(64, 3, 0)
                + GiveawayLogic.shareCount(64, 3, 1) + GiveawayLogic.shareCount(64, 3, 2));
        // 3 item cho 5 người: 3 người đầu 1 cái, còn lại 0 (không nhân bản)
        assertEquals(1, GiveawayLogic.shareCount(3, 5, 0));
        assertEquals(1, GiveawayLogic.shareCount(3, 5, 2));
        assertEquals(0, GiveawayLogic.shareCount(3, 5, 3));
        assertEquals(0, GiveawayLogic.shareCount(0, 5, 0));
    }

    @Test void pointSplitPerWinner() {
        assertEquals(500, GiveawayLogic.pointPerWinner(1000, 2));
        assertEquals(333, GiveawayLogic.pointPerWinner(1000, 3)); // tròn xuống
        assertEquals(0, GiveawayLogic.pointPerWinner(2, 5), "tổng < số người -> 0 mỗi người");
        assertEquals(0, GiveawayLogic.pointPerWinner(0, 5));
    }

    @Test void inputValidation() {
        assertTrue(GiveawayLogic.validWinnerCount(0));
        assertTrue(GiveawayLogic.validWinnerCount(50));
        assertFalse(GiveawayLogic.validWinnerCount(-1));
        assertFalse(GiveawayLogic.validWinnerCount(1001));
        assertTrue(GiveawayLogic.validDurationSec(60));
        assertFalse(GiveawayLogic.validDurationSec(5));
        assertFalse(GiveawayLogic.validDurationSec(90000));
    }
}
