package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Khung test dung chung: DB that + economy that + notifier/audit ghi lai + dong ho gia. */
final class TestHarness {

    static final long START = 1_700_000_000_000L;

    final DatabaseManager db;
    final DuelRepository repository;
    final EconomyManager economy;
    final RecordingNotifier notifier = new RecordingNotifier();
    final RecordingAudit audit = new RecordingAudit();
    final MutableClock clock = new MutableClock(START);
    final ThachDauConfig config = new ThachDauConfig();
    final DuelEngine engine;
    private long seed = 0;

    TestHarness(Path dir) throws Exception {
        db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        repository = new DuelRepository(db);
        repository.registerMigrations();
        db.sync(() -> null);
        economy = new EconomyManager(db);
        PointGateway points = (player, amount, reason, key, actor) ->
                economy.addDirect(player, amount, reason, key, actor).ok();
        BalanceLookup balances = economy::balanceSyncOnDbThread;
        engine = new DuelEngine(repository, points, balances, () -> config, notifier, audit,
                clock::now);
    }

    void startup() throws Exception {
        db.sync(() -> {
            engine.startup();
            return null;
        });
    }

    void give(String player, int amount) throws Exception {
        db.sync(() -> {
            assertTrue(economy.addDirect(player, amount, "test", "seed:" + (seed++), "test").ok());
            return null;
        });
    }

    void setBalance(String player, int value) throws Exception {
        db.sync(() -> {
            int current = economy.balanceSyncOnDbThread(player);
            if (current != value) {
                assertTrue(economy.addDirect(player, value - current, "test",
                        "set:" + (seed++), "test").ok());
            }
            return null;
        });
    }

    int balance(String player) throws Exception {
        return db.sync(() -> economy.balanceSyncOnDbThread(player));
    }

    PlayerSnapshot snap(String name) {
        return new PlayerSnapshot(name, true, true, true, true, false);
    }

    PlayerSnapshot offline(String name) {
        return PlayerSnapshot.offline(name);
    }

    /** Mo mot tran that: A thach B, B chap nhan. */
    long openDuel(String a, String b, long amount) throws Exception {
        return db.sync(() -> {
            assertTrue(engine.request(snap(a), snap(b), amount).ok(), "request phai ok");
            DuelEngine.Result result = engine.accept(snap(b), snap(a));
            assertTrue(result.ok(), "accept phai ok: " + result.code());
            return result.duelId();
        });
    }

    void tick() throws Exception {
        db.sync(() -> {
            engine.tick();
            return null;
        });
    }

    void push(DuelEvent event) throws Exception {
        db.sync(() -> {
            engine.push(event);
            return null;
        });
    }

    DuelRow row(long id) throws Exception {
        return db.sync(() -> repository.findDuel(id).orElseThrow());
    }

    static final class MutableClock {
        private long now;

        MutableClock(long start) {
            this.now = start;
        }

        long now() {
            return now;
        }

        void advance(long millis) {
            now += millis;
        }
    }

    static final class RecordingAudit implements AuditSink {
        final List<String> entries = new ArrayList<>();

        @Override
        public void record(String actor, String action, String target, String detail, String result) {
            entries.add(actor + "|" + action + "|" + target + "|" + detail + "|" + result);
        }

        boolean has(String action) {
            return entries.stream().anyMatch(entry -> entry.contains("|" + action + "|"));
        }
    }

    static final class RecordingNotifier implements DuelNotifier {
        final List<String> chats = new ArrayList<>();
        final List<String> sounds = new ArrayList<>();
        final List<String> broadcasts = new ArrayList<>();
        final List<SoundSlot> broadcastSounds = new ArrayList<>();
        final List<String> alerts = new ArrayList<>();
        final List<String> bars = new ArrayList<>();
        final List<DuelInvite> invites = new ArrayList<>();
        final List<Boolean> canAcceptFlags = new ArrayList<>();

        @Override
        public void chat(String player, String text) {
            chats.add(player + "|" + text);
        }

        @Override
        public void chatLines(String player, List<String> lines) {
            for (String line : lines) {
                chat(player, line);
            }
        }

        @Override
        public void invite(DuelInvite invite, String challengerName, String targetName,
                           boolean canAccept, int targetBalance) {
            invites.add(invite);
            canAcceptFlags.add(canAccept);
        }

        @Override
        public void sound(String player, SoundSlot slot) {
            sounds.add(player + "|" + slot.name());
        }

        @Override
        public void broadcast(String text) {
            broadcasts.add(text);
        }

        @Override
        public void broadcastSound(SoundSlot slot) {
            broadcastSounds.add(slot);
        }

        @Override
        public void startBossbar(String player, String opponent, long endsAt, long startsAt) {
            bars.add("start|" + player + "|" + opponent);
        }

        @Override
        public void stopBossbar(String player) {
            bars.add("stop|" + player);
        }

        @Override
        public void stopAllBossbars() {
            bars.add("stopAll");
        }

        @Override
        public void adminAlert(String text) {
            alerts.add(text);
        }

        boolean saidTo(String player, String fragment) {
            return chats.stream().anyMatch(entry -> entry.startsWith(player + "|")
                    && entry.contains(fragment));
        }

        boolean hasSound(String player, SoundSlot slot) {
            return sounds.contains(player + "|" + slot.name());
        }
    }
}
