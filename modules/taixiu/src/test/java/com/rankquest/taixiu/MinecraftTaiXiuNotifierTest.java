package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftTaiXiuNotifierTest {

    @Test
    void bossbarRemainsVisibleUntilTheSessionDeadline() {
        long openedAt = 1_000L;
        long closesAt = 61_000L;

        assertEquals(1.0f,
                MinecraftTaiXiuNotifier.countdownProgress(openedAt, closesAt, openedAt));
        assertTrue(MinecraftTaiXiuNotifier.countdownProgress(
                openedAt, closesAt, closesAt - 1) > 0.0f);
        assertEquals(0.0f,
                MinecraftTaiXiuNotifier.countdownProgress(openedAt, closesAt, closesAt));
    }

    @Test
    void countdownRoundsRemainingTimeUp() {
        long closesAt = 61_000L;

        assertEquals(2, MinecraftTaiXiuNotifier.countdownSeconds(closesAt, closesAt - 1_001));
        assertEquals(1, MinecraftTaiXiuNotifier.countdownSeconds(closesAt, closesAt - 1));
        assertEquals(0, MinecraftTaiXiuNotifier.countdownSeconds(closesAt, closesAt));
    }
}
