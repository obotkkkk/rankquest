package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U3: 100.000 phien cho ca bon to hop (renderer bat/tat x exposeSeed bat/tat).
 * Khong dung DB: chi chay dung cac ham that su quyet dinh tien va hien thi
 * (ProvablyFair, TaiXiuEngine.payout/tax, DisplayBus + CountdownRenderer,
 * TaiXiuCommands text builders). Muc tieu: xuc xac va Point giong het nhau.
 */
class SimulationFourCombosTest {

    private static final int SESSIONS = 100_000;
    private static final int PLAYERS = 4;
    private static final long START_BANK = 10_000_000_000L;
    private static final long START_BALANCE = 1_000_000_000L;

    @Test
    void bonToHopChoCungXucXacVaBaoToanPoint() throws Exception {
        Result baseline = null;
        for (boolean renderer : new boolean[]{false, true}) {
            for (boolean exposeSeed : new boolean[]{false, true}) {
                Result result = simulate(renderer, exposeSeed);

                assertEquals(SESSIONS, result.settledSessions());
                assertEquals(result.initialPoints(), result.finalPoints(),
                        "Point phai bao toan: renderer=" + renderer + ", exposeSeed=" + exposeSeed);
                assertTrue(result.houseEdge() > 0.0, "nha cai phai duong");
                assertTrue(Math.abs(result.houseEdge() - 7.25 / 216.0) < 0.01,
                        "house edge " + result.houseEdge());

                if (baseline == null) {
                    baseline = result;
                    continue;
                }
                assertEquals(baseline.diceDigest(), result.diceDigest(),
                        "xuc xac phai giong het giua cac to hop");
                assertEquals(baseline.finalBank(), result.finalBank());
                assertEquals(baseline.finalBalances(), result.finalBalances());
                assertEquals(baseline.finalPoints(), result.finalPoints());
            }
        }
        System.out.println("[U3] 4 to hop x " + SESSIONS + " phien: dice "
                + baseline.diceDigest().substring(0, 16) + "…, bank "
                + baseline.finalBank() + ", points " + baseline.finalPoints()
                + ", houseEdge " + String.format("%.4f", baseline.houseEdge()));
    }

    private static Result simulate(boolean renderer, boolean exposeSeed) throws Exception {
        TaiXiuConfig config = new TaiXiuConfig();
        config.rules.taxPercent = 5; // cong legacy (Core TaxService thay o prod)
        config.session.durationSeconds = 60;
        config.session.lockBeforeEndSeconds = 5;
        config.fairness.exposeSeed = exposeSeed;
        Random random = new Random(0x52414E4B51554553L);
        FakeTime time = new FakeTime();
        DisplayBus display = new DisplayBus();
        CountdownRenderer countdown = renderer
                ? new CountdownRenderer(time::nanoTime, time::wall) : null;

        long bank = START_BANK;
        Map<String, Long> balances = new HashMap<>();
        for (int player = 0; player < PLAYERS; player++) {
            balances.put("sim" + player, START_BALANCE);
        }
        long initialPoints = total(bank, balances);
        long totalStake = 0L;
        long winningStake = 0L;
        long losingStake = 0L;
        long totalTax = 0L;
        MessageDigest diceDigest = MessageDigest.getInstance("SHA-256");
        int settled = 0;

        for (long sessionId = 1; sessionId <= SESSIONS; sessionId++) {
            byte[] seedBytes = new byte[32];
            random.nextBytes(seedBytes);
            String seed = HexFormat.of().formatHex(seedBytes);
            String hash = ProvablyFair.seedHash(seed);
            ProvablyFair.Dice dice = ProvablyFair.roll(sessionId, seed,
                    config.rules.disableSpecial);

            long createdAt = time.wall();
            long closesAt = createdAt + config.session.durationSeconds * 1_000L;
            long lockAt = closesAt - config.session.lockBeforeEndSeconds * 1_000L;
            TaiXiuRepository.SessionRecord session = new TaiXiuRepository.SessionRecord(
                    sessionId, "OPEN", seed, hash, null, null, null, null, null, null, false,
                    createdAt, closesAt, lockAt, null, null);

            long totalTai = 0L;
            long totalXiu = 0L;
            long activeStake = 0L;
            long[] stakes = new long[PLAYERS];
            String[] sides = new String[PLAYERS];
            for (int player = 0; player < PLAYERS; player++) {
                String name = "sim" + player;
                long stake = 100L + random.nextInt(901);
                String side = random.nextBoolean() ? "TAI" : "XIU";
                long nextTai = "TAI".equals(side) ? totalTai + stake : totalTai;
                long nextXiu = "XIU".equals(side) ? totalXiu + stake : totalXiu;
                if (Math.abs(nextTai - nextXiu) > bank - activeStake) {
                    continue;
                }
                stakes[player] = stake;
                sides[player] = side;
                totalTai = nextTai;
                totalXiu = nextXiu;
                activeStake += stake;
                balances.compute(name, (key, value) -> value - stake);
                bank += stake;
                totalStake += stake;
            }

            // Hien thi: mo phien (OPEN) -> khoa cuoc (LOCKED) -> tra thuong (RESULTED)
            if (countdown != null) {
                publish(display, session, totalTai, totalXiu, true, false, time.wall());
                countdown.poll(display.current());
                time.advance(config.session.durationSeconds * 1_000L
                        - config.session.lockBeforeEndSeconds * 1_000L);
                publish(display, session, totalTai, totalXiu, true, false, time.wall());
                countdown.poll(display.current());
            }
            // Chuoi den tay nguoi choi (info/lichsu/luatchoi) dung co exposeSeed that
            List<String> playerText = TaiXiuCommands.infoMessages(session, List.of(), null,
                    display.current(), exposeSeed, time.wall());
            if (!exposeSeed) {
                assertFalse(playerText.toString().contains(hash));
            }

            for (int player = 0; player < PLAYERS; player++) {
                if (stakes[player] == 0) {
                    continue;
                }
                if (dice.outcome() != ProvablyFair.Outcome.SPECIAL
                        && sides[player].equals(dice.outcome().name())) {
                    String name = "sim" + player;
                    long payout = TaiXiuEngine.payout(stakes[player], config, name);
                    long tax = TaiXiuEngine.tax(stakes[player], config, name);
                    totalTax += tax;
                    winningStake += stakes[player];
                    balances.compute(name, (key, value) -> value + payout);
                    bank -= payout;
                } else {
                    losingStake += stakes[player];
                }
            }
            if (countdown != null) {
                publish(display, session, totalTai, totalXiu, false, false, time.wall());
                countdown.poll(display.current());
            }

            diceDigest.update((sessionId + ":" + dice.first() + dice.second() + dice.third()
                    + "/" + dice.total() + "/" + dice.outcome().name())
                    .getBytes(StandardCharsets.UTF_8));
            settled++;
            assertEquals(initialPoints, total(bank, balances),
                    "Point khong bao toan o phien #" + sessionId);
            assertEquals(START_BANK + losingStake - winningStake + totalTax, bank);
            time.advance(1_000L);
        }

        return new Result(HexFormat.of().formatHex(diceDigest.digest()), initialPoints,
                total(bank, balances), bank, Map.copyOf(balances), settled,
                (double) (bank - START_BANK) / totalStake);
    }

    private static void publish(DisplayBus display, TaiXiuRepository.SessionRecord session,
                                long taiStake, long xiuStake, boolean locked, boolean renewedEmpty,
                                long now) {
        List<TaiXiuRepository.BetRecord> bets = new ArrayList<>(2);
        if (taiStake > 0) {
            bets.add(new TaiXiuRepository.BetRecord(session.id(), "sim0", "TAI", taiStake,
                    "ACTIVE", 0L, 0L, session.createdAt()));
        }
        if (xiuStake > 0) {
            bets.add(new TaiXiuRepository.BetRecord(session.id(), "sim1", "XIU", xiuStake,
                    "ACTIVE", 0L, 0L, session.createdAt()));
        }
        display.publishSession(new TaiXiuRepository.SessionRecord(
                session.id(), locked ? "LOCKED" : "OPEN", session.seed(), session.seedHash(),
                null, null, null, null, null, null, false, session.createdAt(),
                session.closesAt(), session.lockAt(), null, null),
                bets, true, renewedEmpty, now);
    }

    private static long total(long bank, Map<String, Long> balances) {
        return balances.values().stream().mapToLong(Long::longValue).reduce(bank, Math::addExact);
    }

    private record Result(String diceDigest, long initialPoints, long finalPoints, long finalBank,
                          Map<String, Long> finalBalances, int settledSessions,
                          double houseEdge) {
    }

    private static final class FakeTime {
        private long millis = 1_700_000_000_000L;

        long nanoTime() {
            return millis * 1_000_000L;
        }

        long wall() {
            return millis;
        }

        void advance(long delta) {
            millis += delta;
        }
    }
}
