package com.rankquest.db;


import com.rankquest.api.RankQuestAPI;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.LinkedHashMap;
import java.util.Map;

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
            },
            // v9: bang dang ky migration cua cac module phu
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS module_schema (
                        module_id TEXT PRIMARY KEY,
                        version INTEGER NOT NULL
                    )
                    """
            },
            // v10: index additive cho cac bang xep hang thuong xuyen
            new String[]{
                    "CREATE INDEX IF NOT EXISTS idx_stats_kills ON player_stats(kills DESC, player_name)",
                    "CREATE INDEX IF NOT EXISTS idx_stats_mined ON player_stats(blocks_mined DESC, player_name)",
                    "CREATE INDEX IF NOT EXISTS idx_balance_rank ON points_balance(balance DESC, player_name)"
            },
            // v11: Point thập phân chính xác (BigDecimal), giữ cột integer cũ để tương thích
            new String[]{
                    "ALTER TABLE points_balance ADD COLUMN balance_decimal TEXT NOT NULL DEFAULT '0'",
                    "ALTER TABLE transactions ADD COLUMN amount_decimal TEXT",
                    "ALTER TABLE transactions ADD COLUMN balance_after_decimal TEXT",
                    "ALTER TABLE economy_history ADD COLUMN delta_decimal TEXT",
                    "ALTER TABLE economy_history ADD COLUMN balance_after_decimal TEXT"
            },
            // v12: quỹ máy chủ dùng chung cho toàn bộ module
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS server_bank (
                        id INTEGER PRIMARY KEY CHECK (id = 1),
                        balance_decimal TEXT NOT NULL DEFAULT '0',
                        balance INTEGER NOT NULL DEFAULT 0 CHECK (balance >= 0),
                        updated_at INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS server_bank_transaction (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        idempotency_key TEXT UNIQUE,
                        delta_decimal TEXT NOT NULL,
                        balance_before_decimal TEXT NOT NULL,
                        balance_after_decimal TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        reference TEXT,
                        actor TEXT,
                        created_at INTEGER NOT NULL
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS server_bank_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        delta INTEGER NOT NULL,
                        balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
                        delta_decimal TEXT,
                        balance_before_decimal TEXT,
                        balance_after_decimal TEXT,
                        reason TEXT NOT NULL,
                        reference TEXT,
                        actor TEXT,
                        created_at INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_server_bank_tx_created ON server_bank_transaction(created_at, id)",
                    "CREATE INDEX IF NOT EXISTS idx_server_bank_tx_reason ON server_bank_transaction(reason, id)",
                    "CREATE INDEX IF NOT EXISTS idx_server_bank_log_created ON server_bank_log(created_at, id)",
                    "INSERT OR IGNORE INTO server_bank(id,balance_decimal,balance,updated_at) VALUES (1,'0',0,0)"
            },
            // ---- v13: ha tang Core services (tai khoan, giao dich, thue, pet, module) ----
            new String[]{
                    """
                    CREATE TABLE IF NOT EXISTS core_accounts (
                        account_id      TEXT PRIMARY KEY,
                        account_type    TEXT NOT NULL,
                        owner           TEXT,
                        currency        TEXT NOT NULL DEFAULT 'point',
                        balance_decimal TEXT NOT NULL DEFAULT '0',
                        created_at      INTEGER NOT NULL,
                        updated_at      INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_core_accounts_owner ON core_accounts(owner, account_type)",
                    "INSERT OR IGNORE INTO core_accounts(account_id, account_type, owner, currency, "
                            + "balance_decimal, created_at, updated_at) "
                            + "VALUES ('tax-treasury','TAX_TREASURY',NULL,'point','0',0,0)",
                    """
                    CREATE TABLE IF NOT EXISTS core_transactions (
                        id                    TEXT PRIMARY KEY,
                        type                  TEXT NOT NULL,
                        tax_category          TEXT,
                        reason                TEXT,
                        source_account        TEXT,
                        target_account        TEXT,
                        amount_decimal        TEXT NOT NULL,
                        tax_decimal           TEXT NOT NULL DEFAULT '0',
                        final_amount_decimal  TEXT NOT NULL,
                        source_before_decimal TEXT,
                        source_after_decimal  TEXT,
                        target_before_decimal TEXT,
                        target_after_decimal  TEXT,
                        currency              TEXT NOT NULL DEFAULT 'point',
                        idempotency_key       TEXT,
                        actor                 TEXT,
                        metadata              TEXT,
                        created_at            INTEGER NOT NULL
                    )
                    """,
                    "CREATE UNIQUE INDEX IF NOT EXISTS ux_core_tx_idem "
                            + "ON core_transactions(idempotency_key) WHERE idempotency_key IS NOT NULL",
                    "CREATE INDEX IF NOT EXISTS idx_core_tx_created ON core_transactions(created_at, id)",
                    "CREATE INDEX IF NOT EXISTS idx_core_tx_source ON core_transactions(source_account, created_at)",
                    "CREATE INDEX IF NOT EXISTS idx_core_tx_target ON core_transactions(target_account, created_at)",
                    """
                    CREATE TABLE IF NOT EXISTS core_tax_overrides (
                        category    TEXT PRIMARY KEY,
                        enabled     INTEGER,
                        mode        TEXT,
                        rate        TEXT,
                        fixed_tax   TEXT,
                        min_tax     TEXT,
                        max_tax     TEXT,
                        tax_side    TEXT,
                        per_item    INTEGER,
                        updated_at  INTEGER NOT NULL,
                        updated_by  TEXT
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS core_tax_exemptions (
                        scope      TEXT NOT NULL,
                        value      TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        PRIMARY KEY (scope, value)
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS core_tax_history (
                        id                    INTEGER PRIMARY KEY AUTOINCREMENT,
                        transaction_id        TEXT,
                        category              TEXT NOT NULL,
                        base_amount_decimal   TEXT NOT NULL,
                        rate                  TEXT,
                        tax_amount_decimal    TEXT NOT NULL,
                        exempt                INTEGER NOT NULL DEFAULT 0,
                        exemption_reason      TEXT,
                        account_key           TEXT,
                        created_at            INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_core_tax_history_created ON core_tax_history(created_at)",
                    """
                    CREATE TABLE IF NOT EXISTS core_pets (
                        pet_id      TEXT PRIMARY KEY,
                        owner_uuid  TEXT NOT NULL,
                        owner_name  TEXT NOT NULL COLLATE NOCASE,
                        pet_type    TEXT NOT NULL,
                        level       INTEGER NOT NULL DEFAULT 1,
                        experience  TEXT NOT NULL DEFAULT '0',
                        rarity      TEXT,
                        active      INTEGER NOT NULL DEFAULT 0,
                        attributes  TEXT,
                        abilities   TEXT,
                        metadata    TEXT,
                        created_at  INTEGER NOT NULL,
                        updated_at  INTEGER NOT NULL
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_core_pets_owner ON core_pets(owner_uuid, active)",
                    "CREATE INDEX IF NOT EXISTS idx_core_pets_name ON core_pets(owner_name)",
                    """
                    CREATE TABLE IF NOT EXISTS core_modules (
                        module_id     TEXT PRIMARY KEY,
                        version       TEXT,
                        api_version   INTEGER,
                        required_deps TEXT,
                        optional_deps TEXT,
                        registered_at INTEGER NOT NULL
                    )
                    """
            },
            // ---- v14: thue mo rong (Pet modifier, routing, TNCN dinh ky) ----
            new String[]{
                    "ALTER TABLE core_transactions ADD COLUMN tax_original_decimal TEXT",
                    "ALTER TABLE core_transactions ADD COLUMN tax_reduction_decimal TEXT",
                    "ALTER TABLE core_transactions ADD COLUMN tax_bank_decimal TEXT",
                    "ALTER TABLE core_transactions ADD COLUMN tax_burn_decimal TEXT",
                    "ALTER TABLE core_transactions ADD COLUMN tax_modifiers TEXT",
                    "ALTER TABLE core_transactions ADD COLUMN income_source TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN original_tax_decimal TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN reduction_decimal TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN bank_decimal TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN burn_decimal TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN modifier_sources TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN income_source TEXT",
                    "ALTER TABLE core_tax_history ADD COLUMN player_name TEXT",
                    "ALTER TABLE core_tax_overrides ADD COLUMN minimum_amount TEXT",
                    "CREATE INDEX IF NOT EXISTS idx_core_tax_history_category "
                            + "ON core_tax_history(category, created_at)",
                    "CREATE INDEX IF NOT EXISTS idx_core_tax_history_player "
                            + "ON core_tax_history(player_name, created_at)",
                    """
                    CREATE TABLE IF NOT EXISTS core_tax_settings (
                        key        TEXT PRIMARY KEY,
                        value      TEXT,
                        updated_at INTEGER NOT NULL,
                        updated_by TEXT
                    )
                    """,
                    """
                    CREATE TABLE IF NOT EXISTS core_income_tax (
                        collection_id          TEXT PRIMARY KEY,
                        player_name            TEXT NOT NULL COLLATE NOCASE,
                        period_index           INTEGER NOT NULL,
                        period_start           INTEGER NOT NULL,
                        period_end             INTEGER NOT NULL,
                        assessed_at            INTEGER NOT NULL,
                        base_balance_decimal   TEXT NOT NULL,
                        original_tax_decimal   TEXT NOT NULL,
                        reduction_decimal      TEXT NOT NULL DEFAULT '0',
                        final_tax_decimal      TEXT NOT NULL,
                        balance_after_decimal  TEXT NOT NULL,
                        modifier_sources       TEXT,
                        brackets               TEXT,
                        transaction_id         TEXT
                    )
                    """,
                    "CREATE UNIQUE INDEX IF NOT EXISTS ux_core_income_tax_period "
                            + "ON core_income_tax(player_name, period_index)",
                    "CREATE INDEX IF NOT EXISTS idx_core_income_tax_player "
                            + "ON core_income_tax(player_name, assessed_at)",
                    """
                    CREATE TABLE IF NOT EXISTS core_income_tax_state (
                        player_name      TEXT PRIMARY KEY COLLATE NOCASE,
                        first_seen_at    INTEGER NOT NULL,
                        last_period      INTEGER NOT NULL,
                        last_collected_at INTEGER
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
    private volatile long slowestTaskMs;
    private final AtomicLong serverSyncCalls = new AtomicLong();
    private static final ConcurrentHashMap<String, Long> DENIED_AUDIT_LAST =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> SYNC_WARN_LAST =
            new ConcurrentHashMap<>();
    private final Map<String, List<String[]>> pendingModuleMigrations = new LinkedHashMap<>();
    private final Map<String, List<String[]>> moduleMigrations = new LinkedHashMap<>();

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
            repairLegacyDecimalBalances();
            ready = true;
            flushPendingModuleMigrations();
            LOGGER.info("[RankQuest] SQLite san sang: {} (schema v{})", dbFile, version());
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong mo duoc SQLite: {}", e.toString());
            close();
        }
    }

    private void migrate() throws SQLException {
        int current = version();
        for (int v = current; v < MIGRATIONS.size(); v++) {
            if (v == current) {
                backupBeforeMigration(current, MIGRATIONS.size());
            }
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

    /**
     * Dong bo so du cu: DB truoc v11 chi co cot balance (integer), migration v11 them
     * balance_decimal mac dinh '0' nen /point (doc decimal) thay 0 trong khi /top (doc integer)
     * van thay so cu. Chay lai moi lan khoi dong; idempotent.
     */
    private void repairLegacyDecimalBalances() throws SQLException {
        try (Statement st = connection.createStatement()) {
            int updated = st.executeUpdate(
                    "UPDATE points_balance SET balance_decimal = CAST(balance AS TEXT) "
                            + "WHERE balance > 0 AND (balance_decimal IS NULL "
                            + "OR TRIM(balance_decimal) = '' OR CAST(balance_decimal AS REAL) = 0)");
            if (updated > 0) {
                LOGGER.info("[RankQuest] da dong bo {} so du Point cu sang dinh dang thap phan", updated);
            }
        }
    }

    private void backupBeforeMigration(int oldVersion, int targetVersion) {
        if (oldVersion >= targetVersion) {
            return;
        }
        try {
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA wal_checkpoint(FULL)");
            }
            Path backup = dbFile.resolveSibling(
                    dbFile.getFileName() + ".bak-v" + oldVersion + "-" + System.currentTimeMillis());
            if (Files.exists(dbFile)) {
                Files.copy(dbFile, backup);
                LOGGER.info("[RankQuest] da backup DB truoc migration: {}", backup);
            }
            List<Path> backups;
            try (var stream = Files.list(dbFile.getParent())) {
                backups = stream
                        .filter(path -> path.getFileName().toString().startsWith(
                                dbFile.getFileName() + ".bak-v"))
                        .sorted((a, b) -> b.getFileName().toString().compareTo(
                                a.getFileName().toString()))
                        .toList();
            }
            for (int i = 3; i < backups.size(); i++) {
                Files.deleteIfExists(backups.get(i));
            }
        } catch (IOException | SQLException e) {
            LOGGER.warn("[RankQuest] khong backup duoc DB truoc migration: {}", e.toString());
        }
    }

    /** Phien ban schema moi nhat ma build nay ho tro (dung cho test va chan doan). */
    public static int latestSchemaVersion() {
        return MIGRATIONS.size();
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
        long pending = queued.incrementAndGet();
        if (pending >= 500) {
            LOGGER.warn("[RankQuest] DB pendingTasks cao: {} (task '{}')", pending, taskName);
        }
        executor.execute(() -> {
            try {
                long started = System.nanoTime();
                task.run();
                long elapsed = (System.nanoTime() - started) / 1_000_000L;
                if (elapsed > slowestTaskMs) {
                    slowestTaskMs = elapsed;
                }
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] loi tac vu DB '{}': {}", taskName, t.toString());
            } finally {
                queued.decrementAndGet();
            }
        });
    }

    /** Chay dong bo tren thread DB (dung cho shutdown/flush). Nen dung *Async neu co callback. */
    /** Dang chay tren thread DB? (goi lai sync() tu day se deadlock -> phai chay truc tiep). */
    public boolean onDbThread() {
        return Thread.currentThread() == dbThread;
    }

    public <T> T sync(java.util.concurrent.Callable<T> callable) throws Exception {
        if (!ready || executor == null) {
            throw new IllegalStateException("DB chua san sang");
        }
        var server = RankQuestAPI.server();
        if (server != null && server.isSameThread()) {
            long now = System.currentTimeMillis();
            serverSyncCalls.incrementAndGet();
            for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                String className = frame.getClassName();
                if (className.startsWith("com.rankquest.")) {
                    String functionName = className + "#" + frame.getMethodName();
                    Long last = SYNC_WARN_LAST.get(functionName);
                    if (last == null || now - last >= 60_000L) {
                        boolean shouldWarn = last == null
                                ? SYNC_WARN_LAST.putIfAbsent(functionName, now) == null
                                : SYNC_WARN_LAST.replace(functionName, last, now);
                        if (shouldWarn) {
                            LOGGER.warn("[RankQuest] db.sync() duoc goi tren server thread tai {} - nen dung ham *Async",
                                    functionName);
                        }
                    }
                    break;
                }
            }
        }
        if (onDbThread()) {
            // Goi long nhau tu chinh thread DB (vd. perksFor() trong luc accept quest):
            // chay truc tiep, khong xep hang lai -> khong con TimeoutException.
            return callable.call();
        }
        return executor.submit(callable).get(15, TimeUnit.SECONDS);
    }

    private static String findServerThreadCaller() {
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String className = frame.getClassName();
            if (className.startsWith("com.rankquest.")
                    && !className.equals(DatabaseManager.class.getName())) {
                return className + "#" + frame.getMethodName();
            }
        }
        return "unknown-server-thread-call";
    }

    /** Chay mot transaction tren thread DB, khong quan ly tren server thread. */
    public <T> T inTransaction(Callable<T> callable) throws Exception {
        if (callable == null) {
            throw new IllegalArgumentException("Callable khong duoc rong");
        }
        if (!ready || executor == null) {
            throw new IllegalStateException("DB chua san sang");
        }
        if (onDbThread()) {
            return inTransactionOnDbThread(callable);
        }
        try {
            return sync(() -> inTransactionOnDbThread(callable));
        } catch (Exception e) {
            Throwable cause = e instanceof ExecutionException && e.getCause() != null
                    ? e.getCause()
                    : e;
            if (cause instanceof Exception checked) {
                throw checked;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }

    private <T> T inTransactionOnDbThread(Callable<T> callable) throws Exception {
        boolean oldAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T value = callable.call();
            connection.commit();
            return value;
        } catch (Throwable t) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                LOGGER.warn("[RankQuest] rollback that bai: {}", rollbackError.toString());
            }
            if (t instanceof Exception checked) {
                throw checked;
            }
            if (t instanceof Error error) {
                throw error;
            }
            throw new Exception(t);
        } finally {
            try {
                connection.setAutoCommit(oldAutoCommit);
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] khong khoi phuc autoCommit={}: {}",
                        oldAutoCommit, e.toString());
            }
        }
    }

    /**
     * Dang ky migration additive cho module.
     * Moi String[] la mot migration va moi index bat dau tu 1.
     */
    public synchronized void registerModuleMigrations(String moduleId, List<String[]> migrations) {
        if (moduleId == null || moduleId.isBlank()) {
            throw new IllegalArgumentException("moduleId khong duoc rong");
        }
        if (migrations == null) {
            throw new IllegalArgumentException("Danh sach migration khong duoc rong");
        }
        moduleMigrations.put(moduleId, List.copyOf(migrations));
        if (!ready) {
            pendingModuleMigrations.put(moduleId, List.copyOf(migrations));
            return;
        }
        async("module-migration:" + moduleId,
                () -> applyModuleMigrations(moduleId, List.copyOf(migrations)));
    }

    private synchronized void flushPendingModuleMigrations() {
        for (Map.Entry<String, List<String[]>> entry : pendingModuleMigrations.entrySet()) {
            moduleMigrations.put(entry.getKey(), entry.getValue());
            async("module-migration:" + entry.getKey(),
                    () -> applyModuleMigrations(entry.getKey(), entry.getValue()));
        }
        pendingModuleMigrations.clear();
    }

    private void applyModuleMigrations(String moduleId, List<String[]> migrations) {
        try {
            int current = sync(() -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT version FROM module_schema WHERE module_id=?")) {
                    ps.setString(1, moduleId);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getInt(1) : 0;
                    }
                }
            });
            for (int i = current; i < migrations.size(); i++) {
                final int migrationIndex = i;
                inTransaction(() -> {
                    try (Statement st = connection.createStatement()) {
                        for (String sql : migrations.get(migrationIndex)) {
                            st.execute(sql);
                        }
                        try (PreparedStatement ps = connection.prepareStatement(
                                "INSERT INTO module_schema(module_id,version) VALUES (?,?) "
                                        + "ON CONFLICT(module_id) DO UPDATE SET version=excluded.version")) {
                            ps.setString(1, moduleId);
                            ps.setInt(2, migrationIndex + 1);
                            ps.executeUpdate();
                        }
                    }
                    return null;
                });
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] migration module '{}' loi: {}", moduleId, e.toString());
        }
    }

    public Connection connection() {
        return connection;
    }

    public long pendingTasks() {
        return queued.get();
    }

    public long slowestTaskMs() {
        return slowestTaskMs;
    }

    public long serverSyncCalls() {
        return serverSyncCalls.get();
    }

    /** Ghi audit log (dung cho moi thao tac quan tri). */
    public void audit(String actor, String action, String target, String detail, String result) {
        if ("DENIED".equals(result)) {
            long now = System.currentTimeMillis();
            String key = String.valueOf(actor).toLowerCase() + "|" + String.valueOf(action).toLowerCase();
            Long last = DENIED_AUDIT_LAST.putIfAbsent(key, now);
            if (last != null && now - last < 10_000L) {
                return;
            }
            if (last != null) {
                DENIED_AUDIT_LAST.put(key, now);
            }
        }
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
        ready = false;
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
