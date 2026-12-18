package com.rankquest.veso;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test thuan JUnit cho luat choi: multiset matching, bang thuong, bitmask 7 o. */
class VesoMathTest {

    @Test
    void matchesUseMultisetSoDuplicatesAreNotDoubleCounted() {
        String[] target = {"minecraft:diamond", "minecraft:diamond", "minecraft:coal",
                "minecraft:bread", "minecraft:apple", "minecraft:bone", "minecraft:iron_ingot"};

        // 2 diamond trong ve khop 2 diamond trong muc tieu
        assertEquals(2, VesoMath.matches(new String[]{"minecraft:diamond", "minecraft:diamond",
                "minecraft:air_a", "minecraft:air_b", "minecraft:air_c", "minecraft:air_d",
                "minecraft:air_e"}, target));

        // Muc tieu chi co 1 diamond -> ve co 2 diamond chi duoc tinh 1
        String[] targetOneDiamond = {"minecraft:diamond", "minecraft:coal", "minecraft:bread",
                "minecraft:apple", "minecraft:bone", "minecraft:iron_ingot", "minecraft:stone"};
        String[] twoDiamonds = {"minecraft:diamond", "minecraft:coal", "minecraft:bread",
                "minecraft:apple", "minecraft:bone", "minecraft:iron_ingot", "minecraft:diamond"};
        assertEquals(6, VesoMath.matches(twoDiamonds, targetOneDiamond));

        // 7/7 khi trung khop day du (thu tu khong quan trong)
        String[] perfect = {"minecraft:iron_ingot", "minecraft:diamond", "minecraft:coal",
                "minecraft:bread", "minecraft:apple", "minecraft:bone", "minecraft:diamond"};
        assertEquals(7, VesoMath.matches(perfect, target));
    }

    @Test
    void emptyAndNullInputsScoreZero() {
        assertEquals(0, VesoMath.matches(null, null));
        assertEquals(0, VesoMath.matches(new String[0], new String[]{"minecraft:stone"}));
        assertEquals(0, VesoMath.matches(new String[]{"minecraft:stone"}, new String[0]));
    }

    @Test
    void rewardTableMatchesSpecification() {
        long[] table = VesoMath.DEFAULT_REWARDS;
        assertEquals(0L, VesoMath.reward(table, 0));
        assertEquals(10L, VesoMath.reward(table, 1));
        assertEquals(30L, VesoMath.reward(table, 2));
        assertEquals(200L, VesoMath.reward(table, 3));
        assertEquals(2_000L, VesoMath.reward(table, 4));
        assertEquals(25_000L, VesoMath.reward(table, 5));
        assertEquals(250_000L, VesoMath.reward(table, 6));
        assertEquals(2_000_000L, VesoMath.reward(table, 7));
        // Khong bao gio vuot tran, ke ca khi cau hinh dat cao hon
        assertEquals(VesoMath.MAX_REWARD, VesoMath.reward(new long[]{9_000_000L}, 7));
        assertEquals(0L, VesoMath.reward(null, 7) - 2_000_000L);
    }

    @Test
    void maskTracksSevenSlots() {
        int mask = 0;
        assertFalse(VesoMath.allRevealed(mask));
        for (int i = 0; i < VesoItems.SLOTS; i++) {
            mask = VesoMath.reveal(mask, i);
            assertTrue(VesoMath.isRevealed(mask, i));
            assertEquals(i + 1, VesoMath.revealedCount(mask));
        }
        assertTrue(VesoMath.allRevealed(mask));
        assertEquals(VesoMath.fullMask(), mask);
        // Slot ngoai pham vi khong lam hong mask
        assertEquals(mask, VesoMath.reveal(mask, 7));
        assertEquals(mask, VesoMath.reveal(mask, -1));
        assertFalse(VesoMath.isRevealed(mask, 9));
    }

    @Test
    void joinAndSplitRoundTrip() {
        String[] items = VesoItems.roll(new Random(5));
        String text = VesoMath.join(items);
        String[] parsed = VesoMath.split(text);
        assertEquals(7, parsed.length);
        for (int i = 0; i < items.length; i++) {
            assertEquals(items[i], parsed[i]);
        }
        assertEquals("", VesoMath.join(null));
        assertEquals(0, VesoMath.split("").length);
    }

    @Test
    void dayKeyFollowsHoChiMinhTimezone() {
        java.time.ZoneId zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        // 2026-01-01 00:00 gio VN = 2025-12-31 17:00 UTC
        long instant = java.time.Instant.parse("2025-12-31T17:00:00Z").toEpochMilli();
        assertEquals("2026-01-01", VesoTime.day(instant, zone));
        long before = instant - 1;
        assertEquals("2025-12-31", VesoTime.day(before, zone));
        assertTrue(VesoTime.millisUntilNextReset(instant, zone) == 86_400_000L);
    }
}
