package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Truy cap DB cua module thach dau. Moi phuong thuc phai chay tren thread DB cua core.
 * Cac buoc doi tien deu co cot tien do (stake_a/stake_b/refund_a/refund_b/prize_paid)
 * de khoi phuc sau crash ma khong dua vao config.
 */
public final class DuelRepository {

    public static final String MODULE_ID = "thachdau";
    public static final int REQUIRED_SCHEMA_VERSION = 1;
    public static final String SETTING_STATE = "state";
    public static final String STATE_ON = "ON";
    public static final String STATE_OFF = "OFF";

    public enum LookupStatus {
        FOUND,
        NOT_FOUND,
        ERROR
    }

    /** Ket qua tra cuu giao dich Point theo khoa idempotency (tri-state). */
    public record RecoveryLookup(LookupStatus status, EconomyTransaction transaction,
                                 SQLException error) {
        public RecoveryLookup {
            Objects.requireNonNull(status);
            if ((status == LookupStatus.FOUND) != (transaction != null)
                    || (status == LookupStatus.ERROR) != (error != null)) {
                throw new IllegalArgumentException("Recovery lookup sai trang thai");
            }
        }
    }

    public record EconomyTransaction(String player, int amount, int balanceAfter, long createdAt) {
    }

    private final DatabaseManager db;

    public DuelRepository(DatabaseManager db) {
        this.db = Objects.requireNonNull(db);
    }

    public void registerMigrations() {
        db.registerModuleMigrations(MODULE_ID, ThachDauMigrations.all());
    }

    public int moduleSchemaVersion() throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT version FROM module_schema WHERE module_id=?")) {
            statement.setString(1, MODULE_ID);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    /** Migration chua chay xong: module phai o trang thai DONG. */
    public boolean schemaReady() {
        try {
            return db.sync(this::moduleSchemaVersion) >= REQUIRED_SCHEMA_VERSION;
        } catch (Exception e) {
            return false;
        }
    }

    public <T> T inTransaction(Callable<T> work) throws Exception {
        Objects.requireNonNull(work);
        if (db.onDbThread() && !db.connection().getAutoCommit()) {
            return work.call();
        }
        return db.inTransaction(work);
    }

    public boolean isDbThread() {
        return db.isReady() && db.onDbThread();
    }

    // ---------------- tran dau ----------------

    public long insertDuel(String challenger, String challenged, int amount, long createdAt)
            throws SQLException {
        requireDbThread();
        String keyA = com.rankquest.util.NameKey.of(challenger);
        String keyB = com.rankquest.util.NameKey.of(challenged);
        if (keyA.isEmpty() || keyB.isEmpty()) {
            throw new IllegalArgumentException("Ten nguoi choi khong hop le");
        }
        if (com.rankquest.util.NameKey.same(keyA, keyB)) {
            throw new IllegalArgumentException("Khong the thach dau chinh minh");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("Muc cuoc phai lon hon 0");
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO thachdau_duels(challenger, challenged, amount, state, created_at)
                VALUES (?, ?, ?, 'STAKING', ?)
                """)) {
            statement.setString(1, keyA);
            statement.setString(2, keyB);
            statement.setLong(3, amount);
            statement.setLong(4, createdAt);
            statement.executeUpdate();
        }
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("SELECT last_insert_rowid()")) {
            if (!result.next()) {
                throw new SQLException("Khong lay duoc id tran vua tao");
            }
            return result.getLong(1);
        }
    }

    /** Ghi nhan da tru cuoc cua mot ben; chi khi tran con STAKING va cot chua co tien. */
    public boolean markStake(long duelId, DuelSide side, long amount) throws SQLException {
        requireDbThread();
        if (amount <= 0) {
            throw new IllegalArgumentException("Tien cuoc phai lon hon 0");
        }
        String column = side == DuelSide.A ? "stake_a" : "stake_b";
        return execute("""
                UPDATE thachdau_duels SET %s=?
                WHERE id=? AND state='STAKING' AND %s=0 AND challenger<>challenged
                """.formatted(column, column), amount, duelId) == 1;
    }

    public boolean activate(long duelId, long startsAt, long endsAt) throws SQLException {
        requireDbThread();
        return execute("""
                UPDATE thachdau_duels SET state='ACTIVE', accepted_at=?, ends_at=?
                WHERE id=? AND state='STAKING' AND stake_a>0 AND stake_b>0
                """, startsAt, endsAt, duelId) == 1;
    }

    /** Chot thang/thua: ghi winner/loser/fee/prize/ly do va chuyen ACTIVE -> FINISHED. */
    public boolean finish(long duelId, String winner, String loser, String reason,
                          long fee, long prize, long endedAt) throws SQLException {
        requireDbThread();
        if (winner == null || loser == null) {
            throw new IllegalArgumentException("Ket qua phai co nguoi thang va nguoi thua");
        }
        return execute("""
                UPDATE thachdau_duels
                SET state='FINISHED', winner=?, loser=?, reason=?, fee=?, prize=?, finished_at=?
                WHERE id=? AND state='ACTIVE'
                """, winner, loser, reason, fee, prize, endedAt, duelId) == 1;
    }

    public boolean markPrizePaid(long duelId, long prize) throws SQLException {
        requireDbThread();
        return execute("""
                UPDATE thachdau_duels SET prize_paid=?
                WHERE id=? AND state='FINISHED' AND prize_paid=0 AND prize>=?
                """, prize, duelId, prize) == 1;
    }

    public boolean markRefund(long duelId, DuelSide side, long amount) throws SQLException {
        requireDbThread();
        if (amount <= 0) {
            throw new IllegalArgumentException("Tien hoan phai lon hon 0");
        }
        String column = side == DuelSide.A ? "refund_a" : "refund_b";
        String stakeColumn = side == DuelSide.A ? "stake_a" : "stake_b";
        return execute("""
                UPDATE thachdau_duels SET %s=?
                WHERE id=? AND %s=? AND %s=0
                """.formatted(column, stakeColumn, column), amount, duelId, amount) == 1;
    }

    public boolean markDraw(long duelId, String reason, long endedAt) throws SQLException {
        requireDbThread();
        return execute("""
                UPDATE thachdau_duels SET state='DRAW', reason=?, finished_at=?
                WHERE id=? AND state='ACTIVE'
                """, reason, endedAt, duelId) == 1;
    }

    public boolean cancel(long duelId, String reason, long endedAt) throws SQLException {
        requireDbThread();
        return execute("""
                UPDATE thachdau_duels SET state='CANCELLED', reason=?, finished_at=?
                WHERE id=? AND state='STAKING'
                """, reason, endedAt, duelId) == 1;
    }

    /** Huy mot tran dang ACTIVE bang tay (admin): ACTIVE -> DRAW, khong tu hoan tien. */
    public boolean voidActive(long duelId, String reason, long endedAt) throws SQLException {
        requireDbThread();
        return markDraw(duelId, reason, endedAt);
    }

    public boolean markCrashHandled(long duelId) throws SQLException {
        requireDbThread();
        return execute("UPDATE thachdau_duels SET crash_count=crash_count+1 WHERE id=?",
                duelId) == 1;
    }

    public Optional<DuelRow> findDuel(long duelId) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT * FROM thachdau_duels WHERE id=?")) {
            statement.setLong(1, duelId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(readRow(result)) : Optional.empty();
            }
        }
    }

    /** Tran da ket thuc (DRAW/CANCELLED) nhung con refund do. */
    public List<DuelRow> refundsPending() throws SQLException {
        requireDbThread();
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT * FROM thachdau_duels
                     WHERE state IN ('DRAW', 'CANCELLED')
                       AND (stake_a > refund_a OR stake_b > refund_b)
                     ORDER BY id
                     """)) {
            List<DuelRow> rows = new ArrayList<>();
            while (result.next()) {
                rows.add(readRow(result));
            }
            return List.copyOf(rows);
        }
    }

    /** Cac tran chua ket thuc (STAKING/ACTIVE), dung cho khoi phuc sau crash. */
    public List<DuelRow> incompleteDuels() throws SQLException {
        requireDbThread();
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT * FROM thachdau_duels
                     WHERE state IN ('STAKING', 'ACTIVE') ORDER BY id
                     """)) {
            List<DuelRow> rows = new ArrayList<>();
            while (result.next()) {
                rows.add(readRow(result));
            }
            return List.copyOf(rows);
        }
    }

    /** Tran dang mo cua mot nguoi choi (STAKING hoac ACTIVE), neu co. */
    public Optional<DuelRow> openDuelOf(String playerName) throws SQLException {
        requireDbThread();
        if (playerName == null || playerName.isBlank()) {
            return Optional.empty();
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT * FROM thachdau_duels
                WHERE state IN ('STAKING', 'ACTIVE')
                  AND (challenger=? COLLATE NOCASE OR challenged=? COLLATE NOCASE)
                ORDER BY id DESC LIMIT 1
                """)) {
            statement.setString(1, playerName);
            statement.setString(2, playerName);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(readRow(result)) : Optional.empty();
            }
        }
    }

    /** Tran da chot thang/thua nhung chua tra thuong (crash giua chung). */
    public List<DuelRow> finishedWithoutPrize() throws SQLException {
        requireDbThread();
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("""
                     SELECT * FROM thachdau_duels
                     WHERE state='FINISHED' AND prize_paid=0 AND prize>0 ORDER BY id
                     """)) {
            List<DuelRow> rows = new ArrayList<>();
            while (result.next()) {
                rows.add(readRow(result));
            }
            return List.copyOf(rows);
        }
    }

    /** Cac tran dang ACTIVE (cho thanh dem nguoc). */
    public List<DuelRow> activeDuels() throws SQLException {
        requireDbThread();
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT * FROM thachdau_duels WHERE state='ACTIVE' ORDER BY id")) {
            List<DuelRow> rows = new ArrayList<>();
            while (result.next()) {
                rows.add(readRow(result));
            }
            return List.copyOf(rows);
        }
    }

    public List<DuelRow> recentDuels(int limit) throws SQLException {
        requireDbThread();
        if (limit < 1 || limit > 50) {
            throw new IllegalArgumentException("Gioi han lich su phai trong khoang 1..50");
        }
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT * FROM thachdau_duels ORDER BY id DESC LIMIT ?")) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                List<DuelRow> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(readRow(result));
                }
                return List.copyOf(rows);
            }
        }
    }

    // ---------------- cai dat module ----------------

    /** Trang thai ON/OFF luu ben vung; chua co dong nao thi coi nhu ON. */
    public boolean moduleStateOn() throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT value FROM thachdau_settings WHERE key=?")) {
            statement.setString(1, SETTING_STATE);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return true;
                }
                return !STATE_OFF.equalsIgnoreCase(result.getString(1));
            }
        }
    }

    public void setModuleState(boolean on, long updatedAt) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO thachdau_settings(key, value, updated_at)
                VALUES (?, ?, ?)
                ON CONFLICT(key) DO UPDATE SET
                    value=excluded.value, updated_at=excluded.updated_at
                """)) {
            statement.setString(1, SETTING_STATE);
            statement.setString(2, on ? STATE_ON : STATE_OFF);
            statement.setLong(3, updatedAt);
            statement.executeUpdate();
        }
    }

    // ---------------- tra cuu giao dich Point (tri-state) ----------------

    public RecoveryLookup findEconomyTransaction(String idemKey) {
        requireDbThread();
        Objects.requireNonNull(idemKey);
        if (idemKey.isBlank()) {
            throw new IllegalArgumentException("Khoa idempotency khong duoc rong");
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT player_name, amount, balance_after, created_at
                FROM transactions WHERE idempotency_key=?
                """)) {
            statement.setString(1, idemKey);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return new RecoveryLookup(LookupStatus.NOT_FOUND, null, null);
                }
                return new RecoveryLookup(LookupStatus.FOUND, new EconomyTransaction(
                        result.getString(1), result.getInt(2),
                        result.getInt(3), result.getLong(4)), null);
            }
        } catch (SQLException e) {
            return new RecoveryLookup(LookupStatus.ERROR, null, e);
        }
    }

    // ---------------- noi bo ----------------

    private int execute(String sql, Object... params) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                statement.setObject(i + 1, params[i]);
            }
            return statement.executeUpdate();
        }
    }

    private DuelRow readRow(ResultSet result) throws SQLException {
        long startsAt = result.getLong("accepted_at");
        Long starts = result.wasNull() ? null : startsAt;
        long endsAt = result.getLong("ends_at");
        Long ends = result.wasNull() ? null : endsAt;
        long endedAt = result.getLong("finished_at");
        Long ended = result.wasNull() ? null : endedAt;
        return new DuelRow(
                result.getLong("id"),
                result.getString("challenger"),
                result.getString("challenged"),
                result.getLong("amount"),
                result.getLong("fee"),
                result.getLong("prize"),
                DuelState.fromDb(result.getString("state")),
                result.getLong("stake_a"),
                result.getLong("stake_b"),
                result.getLong("prize_paid"),
                result.getLong("refund_a"),
                result.getLong("refund_b"),
                result.getString("winner"),
                result.getString("loser"),
                result.getString("reason"),
                result.getInt("crash_count"),
                result.getLong("created_at"),
                starts,
                ends,
                ended);
    }

    private void requireDbThread() {
        if (!db.isReady() || !db.onDbThread()) {
            throw new IllegalStateException("Duel repository phai chay tren thread DB");
        }
    }
}
