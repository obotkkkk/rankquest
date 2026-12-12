package com.rankquest.db;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SQLite storage. Mot connection, moi thao tac ghi duoc serialize tren mot thread rieng
 * (SPEC.md luat I9: khong query DB tren server thread).
 *
 * Schema v1 chi gom phan P0 can; cac phase sau them migration v2, v3... (khong xoa du lieu cu).
 */
public final class DatabaseManager {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    /** Moi phan tu = mot migration, index + 1 = version. */
    private static final List<String[]> MIGRATIONS = List.<String[]>of(
            // ---- v1: khung P0 ----
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS players (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        last_uuid   TEXT,
                        first_seen  INTEGER NOT NULL,
                        last_seen   INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS points_balance (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        balance     INTEGER NOT NULL DEFAULT 0 CHECK (balance >= 0),
                        updated_at  INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS transactions (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        amount      INTEGER NOT NULL,
                        balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
                        reason      TEXT NOT NULL,
                        idempotency_key TEXT UNIQUE,
                        created_at  INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_tx_player ON transactions(player_name, id DESC)",
                    """
                    CREATE TABLE IF NOT EXISTS admin_audit_logs (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        actor       TEXT NOT NULL,
                        action      TEXT NOT NULL,
                        target      TEXT,
                        detail      TEXT,
                        result      TEXT NOT NULL,
                        created_at  INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_audit_actor ON admin_audit_logs(actor, id DESC)"
            },
            // ---- v2: kinh te Point (P1) ----
            new String[]{
                    "CREATE UNIQUE INDEX IF NOT EXISTS ux_tx_idem ON transactions(idempotency_key) "
                            + "WHERE idempotency_key IS NOT NULL",
                    "CREATE INDEX IF NOT EXISTS idx_tx_reason ON transactions(reason, id DESC)",
                    "CREATE INDEX IF NOT EXISTS idx_balance_updated ON points_balance(updated_at)",
                    """
                    CREATE TABLE IF NOT EXISTS economy_history (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        delta       INTEGER NOT NULL,
                        balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
                        reason      TEXT NOT NULL,
                        actor       TEXT,
                        created_at  INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_econ_player ON economy_history(player_name, id DESC)"
            },
            // ---- v3: nhiem vu ngay (P2) ----
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS daily_quests (
                        day         TEXT NOT NULL,
                        quest_id    TEXT NOT NULL,
                        template_id TEXT NOT NULL,
                        slot        INTEGER NOT NULL,
                        PRIMARY KEY (day, quest_id)
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_dq_day ON daily_quests(day, slot)",
                    """
                    CREATE TABLE IF NOT EXISTS daily_quest_takes (
                        day         TEXT NOT NULL,
                        quest_id    TEXT NOT NULL,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        taken_at    INTEGER NOT NULL,
                        PRIMARY KEY (day, quest_id, player_name)
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS quest_rotation_history (
                        template_id TEXT NOT NULL,
                        day         TEXT NOT NULL,
                        PRIMARY KEY (template_id, day)
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS player_quests (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        day         TEXT NOT NULL,
                        quest_id    TEXT NOT NULL,
                        template_id TEXT NOT NULL,
                        type        TEXT NOT NULL,
                        difficulty  TEXT NOT NULL,
                        target      TEXT NOT NULL,
                        required    INTEGER NOT NULL,
                        progress    INTEGER NOT NULL DEFAULT 0,
                        reward      INTEGER NOT NULL,
                        status      TEXT NOT NULL,
                        accepted_at INTEGER NOT NULL,
                        deadline_at INTEGER NOT NULL,
                        UNIQUE (player_name, day, quest_id)
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_pq_player ON player_quests(player_name, status)",
                    "CREATE INDEX IF NOT EXISTS idx_pq_progress ON player_quests(player_name, type, target, status)",
                    """
                    CREATE TABLE IF NOT EXISTS player_quest_stats (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        completed   INTEGER NOT NULL DEFAULT 0,
                        failed      INTEGER NOT NULL DEFAULT 0
                    )
                    """
            },
            // ---- v4: rank + ve (P3) ----
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS player_ranks (
                        player_name   TEXT NOT NULL COLLATE NOCASE,
                        rank_id       TEXT NOT NULL,
                        source        TEXT NOT NULL,
                        name_override TEXT,
                        price_paid    INTEGER NOT NULL DEFAULT 0,
                        acquired_at   INTEGER NOT NULL,
                        PRIMARY KEY (player_name, rank_id)
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_ranks_owner ON player_ranks(player_name, acquired_at DESC)",
                    """
                    CREATE TABLE IF NOT EXISTS player_active_rank (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        rank_id     TEXT NOT NULL,
                        updated_at  INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS rank_purchases (
                        id          INTEGER PRIMARY KEY AUTOINCREMENT,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        rank_id     TEXT NOT NULL,
                        price       INTEGER NOT NULL,
                        created_at  INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_rank_purchase ON rank_purchases(player_name, id DESC)",
                    """
                    CREATE TABLE IF NOT EXISTS tickets (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        amount      INTEGER NOT NULL DEFAULT 0 CHECK (amount >= 0)
                    )
                    """
            },
            // v5: ve tao rank rieng (/shopvip) - rank tu tao co ten mau + chi so rieng, kho ve theo loai
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS custom_ranks (
                        rank_id          TEXT PRIMARY KEY,
                        owner_name       TEXT NOT NULL COLLATE NOCASE,
                        display          TEXT NOT NULL,
                        prefix           TEXT NOT NULL,
                        ticket_id        TEXT NOT NULL,
                        quest_slots      INTEGER NOT NULL DEFAULT 0,
                        cancel_per_day   INTEGER NOT NULL DEFAULT 0,
                        reward_bonus_pct INTEGER NOT NULL DEFAULT 0,
                        created_at       INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_custom_ranks_owner ON custom_ranks(owner_name, created_at DESC)",
                    """
                    CREATE TABLE IF NOT EXISTS player_tickets (
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        ticket_id   TEXT NOT NULL,
                        amount      INTEGER NOT NULL DEFAULT 0 CHECK (amount >= 0),
                        PRIMARY KEY (player_name, ticket_id)
                    )
                    """
            },
            // v6: thong ke kill/dao + bang TOP (trao thuong hang ngay)
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS player_stats (
                        player_name TEXT PRIMARY KEY COLLATE NOCASE,
                        kills       INTEGER NOT NULL DEFAULT 0,
                        blocks_mined INTEGER NOT NULL DEFAULT 0,
                        updated_at  INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS top_awards (
                        day         TEXT NOT NULL,
                        category    TEXT NOT NULL,
                        position    INTEGER NOT NULL,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        points      INTEGER NOT NULL,
                        PRIMARY KEY (day, category, position)
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS top_holders (
                        category    TEXT NOT NULL,
                        position    INTEGER NOT NULL,
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        updated_at  INTEGER NOT NULL,
                        PRIMARY KEY (category, position)
                    )
                    """
            },
            // v7: them thong ke chan nuoi / nong san / cau ca cho TOP
            new String[]{
                    "ALTER TABLE player_stats ADD COLUMN breeds INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE player_stats ADD COLUMN crops INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE player_stats ADD COLUMN fish INTEGER NOT NULL DEFAULT 0"
            },
            // v8: dem so lan huy nhiem vu theo ngay (khong phu thuoc trang thai dong quest)
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS quest_cancels (
                        player_name TEXT NOT NULL COLLATE NOCASE,
                        day         TEXT NOT NULL,
                        amount      INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY (player_name, day)
                    )
                    """
            }
    );

    private final Path dbFile;
    private ExecutorService executor;
    /** Thread DB duy nhat - dung de phat hien goi lai sync() tu chinh no. */
    private volatile Thread dbThread;
    private Connection connection;
    private volatile boolean ready = false;
    private final AtomicLong queued = new AtomicLong();

    public DatabaseManager(Path configDir) {
        this.dbFile = configDir.resolve("rankquest.db");
    }

    public void init() {
        try {
            Files.createDirectories(dbFile.getParent());
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong tao duoc thu muc DB: {}", dbFile.getParent(), e);
            return;
        }

        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "rankquest-db");
            t.setDaemon(true);
            dbThread = t;
            return t;
        });

        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.toAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA synchronous=NORMAL");
                st.execute("PRAGMA foreign_keys=ON");
                st.execute("PRAGMA busy_timeout=5000");
                // Giam RAM: cache trang SQLite 2MB (mac dinh co the lon hon), khong mmap,
                // WAL tu checkpoint de file -wal khong phinh.
                st.execute("PRAGMA cache_size=-2000");
                st.execute("PRAGMA mmap_size=0");
                st.execute("PRAGMA temp_store=FILE");
                st.execute("PRAGMA wal_autocheckpoint=512");
            }
            migrate();
            ready = true;
            LOGGER.info("[RankQuest] SQLite san sang: {} (schema v{})", dbFile, version());
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong mo duoc SQLite: {}", e.toString());
            close();
        }
    }

    private void migrate() throws SQLException {
        int current = version();
        for (int v = current; v < MIGRATIONS.size(); v++) {
            String[] statements = MIGRATIONS.get(v);
            boolean oldAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (Statement st = connection.createStatement()) {
                for (String sql : statements) {
                    st.execute(sql);
                }
                st.execute("PRAGMA user_version=" + (v + 1));
                connection.commit();
                LOGGER.info("[RankQuest] da chay migration v{}", v + 1);
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(oldAutoCommit);
            }
        }
    }

    public int version() throws SQLException {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public boolean isReady() {
        return ready;
    }

    public Path file() {
        return dbFile;
    }

    /** Chay tac vu DB tren thread rieng. Loi duoc log, khong lam chet server. */
    public void async(String taskName, Runnable task) {
        if (!ready || executor == null) {
            LOGGER.warn("[RankQuest] DB chua san sang, bo qua tac vu '{}'", taskName);
            return;
        }
        if (onDbThread()) {
            try {
                task.run();
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] loi tac vu DB '{}': {}", taskName, t.toString());
            }
            return;
        }
        queued.incrementAndGet();
        executor.execute(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] loi tac vu DB '{}': {}", taskName, t.toString());
            } finally {
                queued.decrementAndGet();
            }
        });
    }

    /** Chay dong bo tren thread DB (dung cho shutdown/flush). */
    /** Dang chay tren thread DB? (goi lai sync() tu day se deadlock -> phai chay truc tiep). */
    public boolean onDbThread() {
        return Thread.currentThread() == dbThread;
    }

    public <T> T sync(java.util.concurrent.Callable<T> callable) throws Exception {
        if (!ready || executor == null) {
            throw new IllegalStateException("DB chua san sang");
        }
        if (onDbThread()) {
            // Goi long nhau tu chinh thread DB (vd. perksFor() trong luc accept quest):
            // chay truc tiep, khong xep hang lai -> khong con TimeoutException.
            return callable.call();
        }
        return executor.submit(callable).get(15, TimeUnit.SECONDS);
    }

    public Connection connection() {
        return connection;
    }

    public long pendingTasks() {
        return queued.get();
    }

    /** Ghi audit log (dung cho moi thao tac quan tri). */
    public void audit(String actor, String action, String target, String detail, String result) {
        async("audit", () -> {
            String sql = "INSERT INTO admin_audit_logs(actor, action, target, detail, result, created_at) "
                    + "VALUES (?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, actor);
                ps.setString(2, action);
                ps.setString(3, target);
                ps.setString(4, detail);
                ps.setString(5, result);
                ps.setLong(6, System.currentTimeMillis() / 1000L);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] khong ghi duoc audit log: {}", e.toString());
            }
        });
    }

    public void close() {
        ready = false;
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                executor.shutdownNow();
            }
            executor = null;
        }
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] dong DB loi: {}", e.toString());
            }
            connection = null;
        }
    }
}
