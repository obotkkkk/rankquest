package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U3: chay dong co that voi bon to hop (renderer bat/tat x exposeSeed bat/tat) va so sanh
 * tung phien: xuc xac, so du, quy, tong Point. Hien thi va co seed khong duoc doi luong tien.
 *
 * So phien mac dinh nho de CI nhanh; chay nghiem thu 100.000 phien bang bien moi truong
 * TAIXIU_SIM_SESSIONS=100000.
 */
class MoneyInvarianceTest {

    private static final int DEFAULT_SESSIONS = 2_000;
    private static final int PLAYERS = 8;
    private static final int CONSERVATION_EVERY = 100;
    /** Moi chunk chay trong mot lan db.sync (core gioi han 15 giay/lan). */
    private static final int CHUNK = 500;

    @Test
    void bonToHopChoCungXucXacVaBaoToanPoint(@TempDir Path dir) throws Exception {
        int sessions = sessions();
        Outcome baseline = null;
        for (boolean renderer : new boolean[]{false, true}) {
            for (boolean exposeSeed : new boolean[]{false, true}) {
                Outcome outcome = run(dir.resolve("combo-renderer-" + renderer
                        + "-expose-" + exposeSeed), renderer, exposeSeed, sessions);

                assertEquals(sessions, outcome.settledSessions(),
                        "moi to hop phai cho ra dung so phien");
                assertEquals(outcome.initialPoints(), outcome.finalPoints(),
                        "Point phai bao toan trong to hop renderer=" + renderer
                                + ",exposeSeed=" + exposeSeed);
                assertTrue(outcome.counts().getOrDefault("TAI", 0) > 0, "phai co phien TAI");
                assertTrue(outcome.counts().getOrDefault("XIU", 0) > 0, "phai co phien XIU");

                if (baseline == null) {
                    baseline = outcome;
                    continue;
                }
                assertEquals(baseline.diceDigest(), outcome.diceDigest(),
                        "xuc xac phai giong het giua cac to hop");
                System.out.println("[U3] engine renderer=" + renderer + " exposeSeed=" + exposeSeed
                        + " -> dice " + outcome.diceDigest().substring(0, 16) + "…, bank "
                        + outcome.finalBank() + ", points " + outcome.finalPoints()
                        + ", sessions " + outcome.settledSessions());
                assertEquals(baseline.finalBank(), outcome.finalBank(),
                        "quy phai giong het giua cac to hop");
                assertEquals(baseline.finalBalances(), outcome.finalBalances(),
                        "so du nguoi choi phai giong het giua cac to hop");
                assertEquals(baseline.finalPoints(), outcome.finalPoints());
                assertEquals(baseline.totalStake(), outcome.totalStake());
                assertEquals(baseline.totalPayout(), outcome.totalPayout());
            }
        }
    }

    private static int sessions() {
        String raw = System.getenv("TAIXIU_SIM_SESSIONS");
        if (raw == null || raw.isBlank()) {
            return DEFAULT_SESSIONS;
        }
        return Integer.parseInt(raw.trim());
    }

    private static Outcome run(Path dir, boolean renderer, boolean exposeSeed, int sessions)
            throws Exception {
        Rig rig = new Rig(dir, renderer, exposeSeed);
        try {
            rig.begin();
            int remaining = sessions;
            while (remaining > 0) {
                int count = Math.min(CHUNK, remaining);
                rig.chunk(count);
                remaining -= count;
            }
            return rig.finish(sessions);
        } finally {
            rig.close();
        }
    }

    /** Mot lan chay: giu nguyen dong co, dong ho gia va trang thai giua cac chunk. */
    private static final class Rig implements AutoCloseable {
        private final DatabaseManager db;
        private final TaiXiuRepository repository;
        private final TaiXiuConfig config;
        private final AtomicClock clock = new AtomicClock(1_000_000L);
        private final MemoryLedger ledger = new MemoryLedger();
        private final DisplayBus display = new DisplayBus();
        private final CountdownRenderer countdown;
        private final TaiXiuEngine engine;
        private final Random bets = new Random(0x544149584955L);
        private long initialPoints;
        private long totalStake;
        private int settled;
        private int index;

        private Rig(Path dir, boolean renderer, boolean exposeSeed) throws Exception {
            db = new DatabaseManager(dir.resolve("rankquest"));
            db.init();
            repository = new TaiXiuRepository(db);
            repository.registerMigrations();
            config = new TaiXiuConfig();
            config.session.durationSeconds = 10;
            config.session.lockBeforeEndSeconds = 1;
            config.session.nextSessionDelaySeconds = 0;
            config.session.autoStart = true;
            config.fairness.exposeSeed = exposeSeed;
            for (int player = 0; player < PLAYERS; player++) {
                ledger.balances.put(playerName(player), 1_000_000L);
            }
            countdown = renderer
                    ? new CountdownRenderer(clock::nanoTime, clock::get) : null;
            engine = new TaiXiuEngine(repository, ledger, () -> config,
                    TaiXiuEventPublisher.DISABLED, TaiXiuNotifier.NOOP, display, clock::get,
                    new SeededRandom(0x52414E4B51554553L));
        }

        private void begin() throws Exception {
            initialPoints = db.sync(() -> {
                engine.advance();
                return ledger.total() + repository.bankBalance();
            });
        }

        /** Chay tren thread DB: khong co chi phi round-trip cho tung phien. */
        private void chunk(int count) throws Exception {
            db.sync(() -> {
                for (int n = 0; n < count; n++) {
                    session();
                }
                return null;
            });
        }

        private void session() throws Exception {
            TaiXiuRepository.SessionRecord session = repository.latestSession().orElseThrow();
            if (!"OPEN".equals(session.state())) {
                throw new IllegalStateException("Phien #" + session.id() + " phai dang mo o vong "
                        + index + " nhung la " + session.state());
            }
            String player = playerName(index % PLAYERS);
            long stake = 100L + bets.nextInt(900);
            String side = bets.nextBoolean() ? "TAI" : "XIU";
            String ref = "sim:" + session.id();
            repository.inTransaction(() -> {
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        session.id(), player, side, stake, "ACTIVE", clock.get()));
                repository.adjustBank(stake, "BET", ref, player, clock.get());
                return null;
            });
            ledger.balances.merge(player, -stake, Long::sum);
            totalStake += stake;
            poll(countdown, display);

            clock.set(session.lockAt());
            engine.advance();
            poll(countdown, display);

            clock.set(session.closesAt());
            engine.advance();
            poll(countdown, display);
            settled++;
            index++;

            if (index % CONSERVATION_EVERY == 0) {
                long total = ledger.total() + repository.bankBalance();
                if (total != initialPoints) {
                    throw new IllegalStateException("Point khong bao toan sau phien #"
                            + session.id() + ": " + total + " != " + initialPoints);
                }
            }
            clock.add(config.session.durationSeconds * 1_000L);
        }

        private Outcome finish(int sessions) throws Exception {
            return db.sync(() -> {
                long finalBank = repository.bankBalance();
                long total = ledger.total() + finalBank;
                if (total != initialPoints) {
                    throw new IllegalStateException("Point khong bao toan cuoi ky: " + total
                            + " != " + initialPoints);
                }
                List<String> dice = diceHistory(db, sessions);
                return new Outcome(digest(dice), initialPoints, total, finalBank,
                        Map.copyOf(ledger.balances), settled, totalStake,
                        totalPayout(db, sessions), outcomeCounts(dice));
            });
        }

        @Override
        public void close() {
            db.close();
        }
    }

    private static void poll(CountdownRenderer countdown, DisplayBus display) {
        if (countdown != null) {
            countdown.poll(display.current());
        }
    }

    private static List<String> diceHistory(DatabaseManager db, int sessions) throws Exception {
        List<String> dice = new ArrayList<>(sessions);
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT id, dice1, dice2, dice3, total, result FROM taixiu_sessions
                     WHERE id <= """ + sessions + " ORDER BY id")) {
            while (result.next()) {
                dice.add(result.getLong(1) + ":" + result.getInt(2) + result.getInt(3)
                        + result.getInt(4) + "/" + result.getInt(5) + "/" + result.getString(6));
            }
        }
        return dice;
    }

    private static long totalPayout(DatabaseManager db, int sessions) throws Exception {
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT COALESCE(SUM(payout), 0) FROM taixiu_bets WHERE session_id <= "
                             + sessions)) {
            return result.next() ? result.getLong(1) : 0L;
        }
    }

    private static Map<String, Integer> outcomeCounts(List<String> dice) {
        Map<String, Integer> counts = new HashMap<>();
        for (String line : dice) {
            counts.merge(line.substring(line.lastIndexOf('/') + 1), 1, Integer::sum);
        }
        return counts;
    }

    private static String digest(List<String> dice) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        for (String line : dice) {
            sha.update(line.getBytes(StandardCharsets.UTF_8));
            sha.update((byte) '\n');
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    private static String playerName(int index) {
        return "sim" + index;
    }

    private record Outcome(String diceDigest, long initialPoints, long finalPoints,
                           long finalBank, Map<String, Long> finalBalances, int settledSessions,
                           long totalStake, long totalPayout,
                           Map<String, Integer> counts) {
    }

    private static final class AtomicClock {
        private long millis;

        private AtomicClock(long millis) {
            this.millis = millis;
        }

        long get() {
            return millis;
        }

        long nanoTime() {
            return millis * 1_000_000L;
        }

        void set(long value) {
            millis = value;
        }

        void add(long delta) {
            millis += delta;
        }
    }

    private static final class MemoryLedger implements PointLedger {
        private final Map<String, Long> balances = new HashMap<>();

        @Override
        public boolean addDirect(String name, int amount, String reason, String key, String actor) {
            balances.merge(name, (long) amount, Long::sum);
            return true;
        }

        long total() {
            return balances.values().stream().mapToLong(Long::longValue).reduce(0L, Math::addExact);
        }
    }

    private static final class SeededRandom extends SecureRandom {
        private final Random random;

        private SeededRandom(long seed) {
            this.random = new Random(seed);
        }

        @Override
        public void nextBytes(byte[] bytes) {
            random.nextBytes(bytes);
        }
    }
}
