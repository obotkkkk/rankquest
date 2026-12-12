package com.rankquest.truyna;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Quan ly phien truy na: boc tham muc tieu, dem nguoc 24h, tra thuong khi bi ha guc.
 *
 * - Khong tu mo SQLite: dung DatabaseManager cua core (sync/async/connection).
 * - Moi thay doi Point di qua EconomyManager voi idempotency key "truyna:&lt;session&gt;:&lt;killer&gt;".
 * - Ten nguoi choi duoc chuan hoa bang NameKey (offline-mode, khong dung UUID).
 * - Bam xoa trang thai ACTIVE -> CLAIMED bang 1 cau UPDATE co dieu kien de khong trao thuong 2 lan.
 */
public final class TruynaManager {

    public enum TickKind {
        NONE, EXPIRED, ROLLED, NO_CANDIDATES
    }

    public record TickResult(TickKind kind, TruynaState state, TruynaState previous) {
        public static TickResult none() {
            return new TickResult(TickKind.NONE, null, null);
        }
    }

    public record ClaimResult(boolean claimed, int reward, int balance, String sessionId,
                              String victim, String killer) {
        public static ClaimResult none() {
            return new ClaimResult(false, 0, 0, null, null, null);
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final String COLS = "id, session_id, target_name, reward, status, started_at, "
            + "expires_at, claimed_by, claimed_at";

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final Predicate<String> isBot;
    private final Predicate<String> isAdmin;
    private final Random random;
    private final java.util.concurrent.atomic.AtomicBoolean tickBusy =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private volatile TruynaConfig config;
    private volatile TruynaState current;

    public TruynaManager(DatabaseManager db, EconomyManager economy, TruynaConfig config,
                         Predicate<String> isBot, Predicate<String> isAdmin) {
        this(db, economy, config, isBot, isAdmin, new Random());
    }

    public TruynaManager(DatabaseManager db, EconomyManager economy, TruynaConfig config,
                         Predicate<String> isBot, Predicate<String> isAdmin, Random random) {
        this.db = db;
        this.economy = economy;
        this.config = config == null ? new TruynaConfig() : config;
        this.isBot = isBot == null ? name -> false : isBot;
        this.isAdmin = isAdmin == null ? name -> false : isAdmin;
        this.random = random == null ? new Random() : random;
    }

    public void setConfig(TruynaConfig newConfig) {
        if (newConfig != null) {
            this.config = newConfig;
        }
    }

    public TruynaConfig config() {
        return config;
    }

    /** Phien gan nhat (cache trong bo nho, duoc cap nhat boi tick/roll/claim). */
    public TruynaState current() {
        return current;
    }

    // ---------------- khoi tao / schema ----------------

    /** Tao bang rieng cua module (CREATE TABLE IF NOT EXISTS, khong dung migration core). */
    public void ensureSchemaSync() {
        try {
            db.sync(() -> {
                ensureSchemaDirect();
                return null;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: khong tao duoc bang ({})", e.toString());
        }
    }

    private void ensureSchemaDirect() throws SQLException {
        try (Statement st = db.connection().createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS truyna_state (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        session_id  TEXT NOT NULL UNIQUE,
                        target_name TEXT NOT NULL COLLATE NOCASE,
                        reward      INTEGER NOT NULL,
                        status      TEXT NOT NULL,
                        started_at  INTEGER NOT NULL,
                        expires_at  INTEGER NOT NULL,
                        claimed_by  TEXT COLLATE NOCASE,
                        claimed_at  INTEGER,
                        created_by  TEXT,
                        created_at  INTEGER NOT NULL
                    )
                    """);
            st.execute("CREATE INDEX IF NOT EXISTS idx_truyna_status ON truyna_state(status, id DESC)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_truyna_target ON truyna_state(target_name)");
        }
    }

    public TruynaState loadSync() {
        try {
            return db.sync(this::loadDirect);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: khong doc duoc trang thai ({})", e.toString());
            return current;
        }
    }

    private TruynaState loadDirect() throws SQLException {
        try (Statement st = db.connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT " + COLS + " FROM truyna_state ORDER BY id DESC LIMIT 1")) {
            TruynaState state = rs.next() ? map(rs) : null;
            current = state;
            return state;
        }
    }

    // ---------------- vong doi (chay tren thread DB) ----------------

    /**
     * Khoi dong module: tao bang, doc trang thai, ket thuc phien qua han va boc muc tieu neu can.
     * Callback chay tren server thread.
     */
    public void startup(List<String> onlineNames, Consumer<TickResult> callback) {
        if (!tickBusy.compareAndSet(false, true)) {
            return;
        }
        db.async("truyna.startup", () -> {
            TickResult result;
            try {
                ensureSchemaDirect();
                result = tickDirect(System.currentTimeMillis(), onlineNames);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] truyna: loi khoi tao ({})", e.toString());
                result = TickResult.none();
            } finally {
                tickBusy.set(false);
            }
            TickResult out = result;
            onServer(() -> callback.accept(out));
        });
    }

    /** Goi moi giay tu server tick; tu ket thuc phien het han va boc muc tieu moi khi den han. */
    public void tickAsync(long nowMs, List<String> onlineNames, Consumer<TickResult> callback) {
        if (!tickBusy.compareAndSet(false, true)) {
            return;
        }
        db.async("truyna.tick", () -> {
            TickResult result;
            try {
                result = tickDirect(nowMs, onlineNames);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] truyna: loi tick ({})", e.toString());
                result = TickResult.none();
            } finally {
                tickBusy.set(false);
            }
            TickResult out = result;
            onServer(() -> callback.accept(out));
        });
    }

    private TickResult tickDirect(long nowMs, List<String> onlineNames) throws SQLException {
        TruynaState state = loadDirect();
        TruynaState previous = null;

        if (state != null && state.status() == TruynaStatus.ACTIVE && nowMs >= state.expiresAt()) {
            expireActiveDirect(nowMs);
            previous = state;
            state = loadDirect();
            if (!rollDue(state, nowMs)) {
                return new TickResult(TickKind.EXPIRED, state, previous);
            }
        }

        if (!rollDue(state, nowMs)) {
            return TickResult.none();
        }

        String target = pickTarget(candidatePoolDirect(onlineNames),
                state == null ? null : state.target());
        if (target == null) {
            return new TickResult(TickKind.NO_CANDIDATES, state, previous);
        }
        TruynaState rolled = createDirect(target, randomReward(), nowMs, "auto");
        LOGGER.info("[RankQuest] truyna: muc tieu moi {} ({} Point)", rolled.target(), rolled.reward());
        return new TickResult(TickKind.ROLLED, rolled, previous);
    }

    /** Da den luc boc muc tieu moi chua? */
    private boolean rollDue(TruynaState state, long nowMs) {
        if (state == null) {
            return true; // lan dau chay: co muc tieu ngay
        }
        if (state.status() == TruynaStatus.ACTIVE) {
            return false;
        }
        if (config.fixedMode()) {
            long next = TruynaTime.nextBoundary(state.startedAt(), config.reset_hour,
                    config.reset_minute, config.zone());
            return nowMs >= next;
        }
        return nowMs >= state.expiresAt();
    }

    // ---------------- lenh admin ----------------

    /** Boc ngau nhien muc tieu moi ngay lap tuc va reset dong ho. */
    public void rerollAsync(String actor, List<String> onlineNames, Consumer<TruynaState> callback) {
        db.async("truyna.reroll", () -> {
            TruynaState result = null;
            try {
                result = rerollDirect(actor, onlineNames, System.currentTimeMillis());
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] truyna: loi reroll ({})", e.toString());
            }
            TruynaState out = result;
            onServer(() -> callback.accept(out));
        });
    }

    public TruynaState rerollSync(String actor, List<String> onlineNames) {
        try {
            return db.sync(() -> rerollDirect(actor, onlineNames, System.currentTimeMillis()));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: loi reroll ({})", e.toString());
            return null;
        }
    }

    public TruynaState rollSync(String actor, List<String> pool) {
        try {
            return db.sync(() -> {
                long now = System.currentTimeMillis();
                TruynaState previous = loadDirect();
                expireActiveDirect(now);
                String target = pickTarget(pool, previous == null ? null : previous.target());
                if (target == null) {
                    current = loadDirect();
                    return null;
                }
                return createDirect(target, randomReward(), now, actor);
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: loi roll ({})", e.toString());
            return null;
        }
    }

    private TruynaState rerollDirect(String actor, List<String> onlineNames, long nowMs) throws SQLException {
        TruynaState previous = loadDirect();
        expireActiveDirect(nowMs);
        String target = pickTarget(candidatePoolDirect(onlineNames),
                previous == null ? null : previous.target());
        if (target == null) {
            current = loadDirect();
            return null;
        }
        TruynaState created = createDirect(target, randomReward(), nowMs, actor);
        db.audit(actor, "truyna.reroll", target, "reward=" + created.reward(), "OK");
        return created;
    }

    /** Chi dinh tay muc tieu (reward &lt;= 0 = random theo cau hinh). */
    public void setTargetAsync(String targetName, int reward, String actor,
                               Consumer<TruynaState> callback) {
        String target = NameKey.of(targetName);
        db.async("truyna.set", () -> {
            TruynaState result = null;
            try {
                if (!target.isEmpty()) {
                    result = setTargetDirect(target, reward, actor, System.currentTimeMillis());
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] truyna: loi dat muc tieu ({})", e.toString());
            }
            TruynaState out = result;
            onServer(() -> callback.accept(out));
        });
    }

    public TruynaState setTargetSync(String targetName, int reward, String actor) {
        String target = NameKey.of(targetName);
        if (target.isEmpty()) {
            return null;
        }
        try {
            return db.sync(() -> setTargetDirect(target, reward, actor, System.currentTimeMillis()));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: loi dat muc tieu ({})", e.toString());
            return null;
        }
    }

    private TruynaState setTargetDirect(String target, int reward, String actor, long nowMs)
            throws SQLException {
        expireActiveDirect(nowMs);
        int amount = reward > 0 ? Math.max(1, reward) : randomReward();
        TruynaState created = createDirect(target, amount, nowMs, actor);
        db.audit(actor, "truyna.set", target, "reward=" + amount, "OK");
        return created;
    }

    /** Huy phien dang mo (chuyen ACTIVE -> EXPIRED). */
    public void clearAsync(String actor, Consumer<Boolean> callback) {
        db.async("truyna.clear", () -> {
            boolean cleared = false;
            try {
                cleared = expireActiveDirect(System.currentTimeMillis());
                loadDirect();
                if (cleared) {
                    db.audit(actor, "truyna.clear", "-", "huy phien dang mo", "OK");
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] truyna: loi huy phien ({})", e.toString());
            }
            boolean out = cleared;
            onServer(() -> callback.accept(out));
        });
    }

    // ---------------- tra thuong ----------------

    /**
     * Chuyen ACTIVE -> CLAIMED va cong Point cho nguoi giet.
     * Idempotency key "truyna:&lt;session&gt;:&lt;killer&gt;" bao dam khong bao gio trao 2 lan.
     */
    public ClaimResult claimSync(String sessionId, String killerName) {
        String killer = NameKey.of(killerName);
        if (sessionId == null || sessionId.isBlank() || killer.isEmpty()) {
            return ClaimResult.none();
        }
        try {
            return db.sync(() -> claimDirect(sessionId, killer));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] truyna: loi tra thuong ({})", e.toString());
            return ClaimResult.none();
        }
    }

    private ClaimResult claimDirect(String sessionId, String killer) throws SQLException {
        Connection conn = db.connection();
        long now = System.currentTimeMillis();

        int updated;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE truyna_state SET status = 'CLAIMED', claimed_by = ?, claimed_at = ? "
                        + "WHERE session_id = ? AND status = 'ACTIVE'")) {
            ps.setString(1, killer);
            ps.setLong(2, now);
            ps.setString(3, sessionId);
            updated = ps.executeUpdate();
        }
        if (updated == 0) {
            // da bi san truoc do hoac phien khong con ACTIVE -> khong trao lai
            loadDirect();
            return ClaimResult.none();
        }

        String victim = null;
        int reward = 0;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT target_name, reward FROM truyna_state WHERE session_id = ?")) {
            ps.setString(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    victim = rs.getString(1);
                    reward = rs.getInt(2);
                }
            }
        }

        EconomyManager.Result result = economy.addSync(killer, reward, "truyna.claim",
                "truyna:" + sessionId + ":" + killer, "truyna");
        if (!result.ok()) {
            LOGGER.error("[RankQuest] truyna: khong cong duoc thuong cho {} ({})", killer, result.error());
        }
        loadDirect();
        return new ClaimResult(true, reward, result.balance(), sessionId, victim, killer);
    }

    // ---------------- boc tham ----------------

    /** Danh sach ung vien tu database core (bang players) hoac tu danh sach online. */
    private List<String> candidatePoolDirect(List<String> onlineNames) throws SQLException {
        if (config.only_online) {
            LinkedHashSet<String> online = new LinkedHashSet<>();
            if (onlineNames != null) {
                for (String raw : onlineNames) {
                    String key = NameKey.of(raw);
                    if (participates(key)) {
                        online.add(key);
                    }
                }
            }
            return new ArrayList<>(online);
        }
        LinkedHashSet<String> pool = new LinkedHashSet<>();
        try (Statement st = db.connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT player_name FROM players")) {
            while (rs.next()) {
                String key = NameKey.of(rs.getString(1));
                if (participates(key)) {
                    pool.add(key);
                }
            }
        }
        return new ArrayList<>(pool);
    }

    /**
     * Chon ngau nhien 1 muc tieu: bo qua bot, (tuy chon) admin, va tranh nguoi vua bi truy na.
     * Tra ve null neu khong con ai hop le.
     */
    public String pickTarget(List<String> pool, String previousTarget) {
        LinkedHashSet<String> filtered = new LinkedHashSet<>();
        if (pool != null) {
            for (String raw : pool) {
                String key = NameKey.of(raw);
                if (!participates(key)) {
                    continue;
                }
                if (config.exclude_admins && isAdmin.test(key)) {
                    continue;
                }
                filtered.add(key);
            }
        }
        if (filtered.isEmpty()) {
            return null;
        }
        List<String> candidates = new ArrayList<>(filtered);
        if (config.avoid_repeat_previous && previousTarget != null && candidates.size() > 1) {
            List<String> without = new ArrayList<>();
            for (String name : candidates) {
                if (!NameKey.same(name, previousTarget)) {
                    without.add(name);
                }
            }
            if (!without.isEmpty()) {
                candidates = without;
            }
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    /** Bot khong duoc tham gia (giong PermissionManager.canParticipate). */
    private boolean participates(String key) {
        return NameKey.isValid(key) && !isBot.test(key);
    }

    private int randomReward() {
        int min = config.minReward();
        int max = config.maxReward();
        if (max <= min) {
            return min;
        }
        return min + random.nextInt(max - min + 1);
    }

    // ---------------- thoi gian cho GUI ----------------

    /** Thoi gian con lai (ms) de hien thi: phien ACTIVE -> han; cho phien moi -> moc boc tiep theo. */
    public long remainingMs(long nowMs) {
        TruynaState state = current;
        long target;
        if (state == null) {
            target = nowMs;
        } else if (state.status() == TruynaStatus.ACTIVE) {
            target = state.expiresAt();
        } else if (config.fixedMode()) {
            target = TruynaTime.nextBoundary(state.startedAt(), config.reset_hour,
                    config.reset_minute, config.zone());
        } else {
            target = state.expiresAt();
        }
        return Math.max(0L, target - nowMs);
    }

    // ---------------- SQL phu tro ----------------

    private boolean expireActiveDirect(long nowMs) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE truyna_state SET status = 'EXPIRED' WHERE status = 'ACTIVE'")) {
            return ps.executeUpdate() > 0;
        }
    }

    private TruynaState createDirect(String target, int reward, long nowMs, String actor)
            throws SQLException {
        String sessionId = "t" + nowMs + "-" + Integer.toHexString(random.nextInt(0xFFFFFF));
        long expiresAt = TruynaTime.expiresAt(nowMs, config.fixedMode(), config.reset_hour,
                config.reset_minute, config.zone());
        String key = NameKey.of(target);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO truyna_state(session_id, target_name, reward, status, started_at, "
                        + "expires_at, claimed_by, claimed_at, created_by, created_at) "
                        + "VALUES (?, ?, ?, 'ACTIVE', ?, ?, NULL, NULL, ?, ?)")) {
            ps.setString(1, sessionId);
            ps.setString(2, key);
            ps.setInt(3, reward);
            ps.setLong(4, nowMs);
            ps.setLong(5, expiresAt);
            ps.setString(6, actor == null ? "system" : actor);
            ps.setLong(7, nowMs);
            ps.executeUpdate();
        }
        TruynaState created = new TruynaState(0L, sessionId, key, reward, TruynaStatus.ACTIVE,
                nowMs, expiresAt, null, 0L);
        current = created;
        return created;
    }

    private static TruynaState map(ResultSet rs) throws SQLException {
        return new TruynaState(
                rs.getLong("id"),
                rs.getString("session_id"),
                rs.getString("target_name"),
                rs.getInt("reward"),
                TruynaStatus.parse(rs.getString("status")),
                rs.getLong("started_at"),
                rs.getLong("expires_at"),
                rs.getString("claimed_by"),
                rs.getLong("claimed_at"));
    }

    private static void onServer(Runnable action) {
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(action);
        } else {
            action.run();
        }
    }
}
