package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProvablyFairTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";

    @Test
    void commitmentAndHmacBlocksMatchIndependentVectors() {
        assertEquals("6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b",
                ProvablyFair.seedHash(SEED));
        assertEquals("e6494974d6ccc96709b81ff51fb583d0b55a4481c701a36e57314edc995e4ea4",
                hex(ProvablyFair.hmacBlock(SEED, 1, 0)));
        assertEquals("96090e52a035eba5d01174912bedc850f6e60892b042de41693ab534c3bd7ab7",
                hex(ProvablyFair.hmacBlock(SEED, 1, 1)));
        assertEquals("dbc0728d2b94161e9e225381fa87fdbf64b9d3524db0ea867fb5a1323afc367e",
                hex(ProvablyFair.hmacBlock(SEED, 1, 2)));
        assertEquals("ae82c1af951d5dbcdd1705c24b85ee2a588066e774a20d8fa83086295efad258",
                hex(ProvablyFair.hmacBlock(SEED, 1, 10)));
        assertEquals("taixiu:7", ProvablyFair.blockMessage(7, 0));
        assertEquals("taixiu:7:1", ProvablyFair.blockMessage(7, 1));
        assertEquals("taixiu:7:2", ProvablyFair.blockMessage(7, 2));
        assertEquals("taixiu:7:10", ProvablyFair.blockMessage(7, 10));
    }

    @Test
    void diceMatchAllFixedVectorsIncludingSpecialReroll() {
        assertDice(1, false, 3, 2, 2, 7, ProvablyFair.Outcome.XIU);
        assertDice(2, false, 6, 4, 4, 14, ProvablyFair.Outcome.TAI);
        assertDice(3, false, 2, 4, 1, 7, ProvablyFair.Outcome.XIU);
        assertDice(42, false, 4, 3, 2, 9, ProvablyFair.Outcome.XIU);
        assertDice(1_000_000, false, 3, 3, 5, 11, ProvablyFair.Outcome.TAI);
        assertDice(230, false, 1, 1, 1, 3, ProvablyFair.Outcome.SPECIAL);
        assertDice(230, true, 2, 1, 4, 7, ProvablyFair.Outcome.XIU);
    }

    @Test
    void streamContinuesToNextBlockWithoutRepeatingAndRejectionConsumesBytes() {
        List<Long> loadedBlocks = new ArrayList<>();
        ProvablyFair.ByteStream stream = new ProvablyFair.ByteStream(index -> {
            loadedBlocks.add(index);
            byte[] block = new byte[32];
            Arrays.fill(block, (byte) index);
            return block;
        });
        for (int i = 0; i < 32; i++) {
            assertEquals(0, stream.nextUnsignedByte());
        }
        assertEquals(1, stream.nextUnsignedByte());
        assertEquals(List.of(0L, 1L), loadedBlocks);

        int[] values = {255, 252, 0, 0, 0, 1, 0, 3};
        AtomicInteger consumed = new AtomicInteger();
        ProvablyFair.Dice dice = ProvablyFair.roll(() -> values[consumed.getAndIncrement()], true);
        assertEquals(8, consumed.get());
        assertEquals(2, dice.first());
        assertEquals(1, dice.second());
        assertEquals(4, dice.third());
    }

    private static void assertDice(long sessionId, boolean disableSpecial,
                                   int first, int second, int third, int total,
                                   ProvablyFair.Outcome outcome) {
        ProvablyFair.Dice dice = ProvablyFair.roll(sessionId, SEED, disableSpecial);
        assertEquals(first, dice.first(), "session " + sessionId + " first die");
        assertEquals(second, dice.second(), "session " + sessionId + " second die");
        assertEquals(third, dice.third(), "session " + sessionId + " third die");
        assertEquals(total, dice.total(), "session " + sessionId + " total");
        assertEquals(outcome, dice.outcome(), "session " + sessionId + " outcome");
    }

    private static String hex(byte[] bytes) {
        return java.util.HexFormat.of().formatHex(bytes);
    }
}
