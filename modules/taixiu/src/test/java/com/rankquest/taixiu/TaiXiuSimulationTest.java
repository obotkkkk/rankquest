package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaiXiuSimulationTest {

    private static final int SESSION_COUNT = 100_000;
    private static final int PLAYER_COUNT = 4;

    @Test
    void simulatesOneHundredThousandSessionsWithConservedPointsAndExpectedHouseEdge() {
        Random random = new Random(0x52414E4B51554553L);
        TaiXiuConfig config = new TaiXiuConfig();
        config.rules.taxPercent = 5; // cong legacy (Core TaxService thay o prod)
        long bank = 10_000_000_000L;
        long initialBank = bank;
        Map<String, Long> balances = new HashMap<>();
        for (int player = 0; player < PLAYER_COUNT; player++) {
            balances.put("player" + player, 1_000_000_000L);
        }
        long initialPoints = totalPoints(bank, balances);
        long totalStakes = 0;
        long specialCount = 0;
        long totalTax = 0;
        long winningStake = 0;
        long losingStake = 0;

        for (long sessionId = 1; sessionId <= SESSION_COUNT; sessionId++) {
            byte[] seedBytes = new byte[32];
            random.nextBytes(seedBytes);
            String seed = java.util.HexFormat.of().formatHex(seedBytes);
            String publishedHash = ProvablyFair.seedHash(seed);
            ProvablyFair.Dice dice = ProvablyFair.roll(sessionId, seed, false);
            if (dice.outcome() == ProvablyFair.Outcome.SPECIAL) {
                specialCount++;
            }

            long totalTai = 0;
            long totalXiu = 0;
            long activeStake = 0;
            long[] stakes = new long[PLAYER_COUNT];
            String[] sides = new String[PLAYER_COUNT];
            for (int player = 0; player < PLAYER_COUNT; player++) {
                String name = "player" + player;
                long stake = 100 + random.nextInt(901);
                String side = random.nextBoolean() ? "TAI" : "XIU";
                long nextTai = "TAI".equals(side) ? totalTai + stake : totalTai;
                long nextXiu = "XIU".equals(side) ? totalXiu + stake : totalXiu;
                long exposure = bank - activeStake;
                if (Math.abs(nextTai - nextXiu) > exposure) {
                    continue;
                }
                stakes[player] = stake;
                sides[player] = side;
                totalTai = nextTai;
                totalXiu = nextXiu;
                activeStake += stake;
                balances.compute(name, (key, value) -> value - stake);
                bank += stake;
                totalStakes += stake;
            }

            for (int player = 0; player < PLAYER_COUNT; player++) {
                if (stakes[player] == 0) {
                    continue;
                }
                if (dice.outcome() != ProvablyFair.Outcome.SPECIAL
                        && sides[player].equals(dice.outcome().name())) {
                    String name = "player" + player;
                    long payout = TaiXiuEngine.payout(stakes[player], config, name);
                    long tax = TaiXiuEngine.tax(stakes[player], config, name);
                    assertEquals(2 * stakes[player] - tax, payout);
                    totalTax += tax;
                    winningStake += stakes[player];
                    balances.compute(name, (key, value) -> value + payout);
                    bank -= payout;
                } else {
                    losingStake += stakes[player];
                }
            }

            assertTrue(bank >= 0, "House bank became negative at session " + sessionId);
            assertEquals(initialPoints, totalPoints(bank, balances),
                    "Point conservation failed at session " + sessionId);
            assertEquals(initialBank + losingStake - winningStake + totalTax, bank);
            String revealedSeed = seed;
            assertEquals(publishedHash, ProvablyFair.seedHash(revealedSeed));
        }

        double observedHouseEdge = (double) (bank - initialBank) / totalStakes;
        double theoreticalHouseEdge = 7.25 / 216.0;
        assertTrue(specialCount > 700 && specialCount < 1_200, "SPECIAL frequency out of range");
        assertTrue(Math.abs(observedHouseEdge - theoreticalHouseEdge) < 0.01,
                "Observed house edge " + observedHouseEdge
                        + " differs from theoretical " + theoreticalHouseEdge);
    }

    private static long totalPoints(long bank, Map<String, Long> balances) {
        return balances.values().stream().mapToLong(Long::longValue)
                .reduce(bank, Math::addExact);
    }
}
