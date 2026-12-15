package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.bank.ServerBankManager;
import java.math.BigDecimal;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

public final class TaiXiuRepository {

    public enum LookupStatus {
        FOUND,
        NOT_FOUND,
        ERROR
    }

    public record SessionDraft(String state, String seed, String seedHash,
                               long createdAt, long closesAt, long lockAt) {
        @Override
        public String toString() {
            return "SessionDraft[state=" + state + ", seed=***, seedHash=***"
                    + ", createdAt=" + createdAt + ", closesAt=" + closesAt
                    + ", lockAt=" + lockAt + ']';
        }
    }

    public record SessionRecord(long id, String state, String seed, String seedHash,
                                String seedRevealed, Integer dice1, Integer dice2, Integer dice3,
                                Integer total, String result, boolean adminOverride,
                                long createdAt, long closesAt, long lockAt,
                                Long resultedAt, Long settledAt) {
        /** Seed khong bao gio di ra log/exception/dump. */
        @Override
        public String toString() {
            return "SessionRecord[id=" + id + ", state=" + state
                    + ", seed=***, seedHash=***, seedRevealed=***"
                    + ", dice=" + dice1 + "-" + dice2 + "-" + dice3
                    + ", total=" + total + ", result=" + result
                    + ", adminOverride=" + adminOverride
                    + ", createdAt=" + createdAt + ", closesAt=" + closesAt
                    + ", lockAt=" + lockAt + ", resultedAt=" + resultedAt
                    + ", settledAt=" + settledAt + ']';
        }
    }

    public record BetDraft(long sessionId, String playerName, String side,
                           long amount, String status, long createdAt) {
    }

    public record BetRecord(long sessionId, String playerName, String side,
                            long amount, String status, long payout, long tax, long createdAt) {
    }

    public record OutboxDraft(String eventId, String type, Long sessionId,
                              String payload, long createdAt, long nextAttemptAt) {
    }

    public record OutboxRecord(long id, String eventId, String type, Long sessionId,
                               String payload, long createdAt, int attempts,
                               long nextAttemptAt, String status, String lastError, Long sentAt) {
    }

    public record EconomyTransaction(String playerName, int amount,
                                     int balanceAfter, long createdAt) {
    }

    public record RecoveryLookup(LookupStatus status, EconomyTransaction transaction,
                                 SQLException error) {
        public RecoveryLookup {
            Objects.requireNonNull(status);
            if ((status == LookupStatus.FOUND) != (transaction != null)
                    || (status == LookupStatus.ERROR) != (error != null)) {
                throw new IllegalArgumentException("Recovery lookup fields do not match status");
            }
        }
    }

    private final DatabaseManager db;
    private final ServerBankManager standaloneServerBank;

    public TaiXiuRepository(DatabaseManager db) {
        this.db = Objects.requireNonNull(db);
        this.standaloneServerBank = new ServerBankManager(db);
    }

    private ServerBankManager coreBank() {
        return RankQuestAPI.isReady() ? RankQuestAPI.serverBank() : standaloneServerBank;
    }

    public void registerMigrations() {
        db.registerModuleMigrations("taixiu", TaiXiuMigrations.all());
    }

    public <T> T inTransaction(Callable<T> work) throws Exception {
        Objects.requireNonNull(work);
        if (db.onDbThread() && !db.connection().getAutoCommit()) {
            return work.call();
        }
        return db.inTransaction(work);
    }

    public int moduleSchemaVersion() throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT version FROM module_schema WHERE module_id=?")) {
            statement.setString(1, "taixiu");
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public boolean isDbThread() {
        return db.isReady() && db.onDbThread();
    }

    public void audit(String actor, String action, String target, String detail, String result) {
        db.audit(actor, action, target, detail, result);
    }

    public long insertSession(SessionDraft session) throws SQLException {
        requireTransaction();
        Objects.requireNonNull(session);
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO taixiu_sessions(state, seed, seed_hash, created_at, closes_at, lock_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            statement.setString(1, session.state());
            statement.setString(2, session.seed());
            statement.setString(3, session.seedHash());
            statement.setLong(4, session.createdAt());
            statement.setLong(5, session.closesAt());
            statement.setLong(6, session.lockAt());
            statement.executeUpdate();
        }
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery("SELECT last_insert_rowid()")) {
            if (!result.next()) {
                throw new SQLException("Could not retrieve inserted session id");
            }
            return result.getLong(1);
        }
    }

    public Optional<SessionRecord> findSession(long sessionId) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT * FROM taixiu_sessions WHERE id=?")) {
            statement.setLong(1, sessionId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(readSession(result)) : Optional.empty();
            }
        }
    }

    public Optional<SessionRecord> latestSession() throws SQLException {
        requireDbThread();
        try (Statement statement = db.connection().createStatement();
             ResultSet result = statement.executeQuery(
                     "SELECT * FROM taixiu_sessions ORDER BY id DESC LIMIT 1")) {
            return result.next() ? Optional.of(readSession(result)) : Optional.empty();
        }
    }

    public List<SessionRecord> recentSessions(int limit) throws SQLException {
        requireDbThread();
        if (limit < 1 || limit > 20) {
            throw new IllegalArgumentException("Session history limit must be in range 1..20");
        }
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT * FROM taixiu_sessions ORDER BY id DESC LIMIT ?")) {
            statement.setInt(1, limit);
            try (ResultSet result = statement.executeQuery()) {
                List<SessionRecord> sessions = new ArrayList<>();
                while (result.next()) {
                    sessions.add(readSession(result));
                }
                return List.copyOf(sessions);
            }
        }
    }

    public List<SessionRecord> sessionsInState(String state) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT * FROM taixiu_sessions WHERE state=? ORDER BY id")) {
            statement.setString(1, state);
            try (ResultSet result = statement.executeQuery()) {
                List<SessionRecord> sessions = new ArrayList<>();
                while (result.next()) {
                    sessions.add(readSession(result));
                }
                return List.copyOf(sessions);
            }
        }
    }

    public void insertBet(BetDraft bet) throws SQLException {
        requireTransaction();
        Objects.requireNonNull(bet);
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO taixiu_bets(session_id, player_name, side, amount, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            statement.setLong(1, bet.sessionId());
            statement.setString(2, bet.playerName());
            statement.setString(3, bet.side());
            statement.setLong(4, bet.amount());
            statement.setString(5, bet.status());
            statement.setLong(6, bet.createdAt());
            statement.executeUpdate();
        }
    }

    public Optional<BetRecord> findBet(long sessionId, String playerName) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT session_id, player_name, side, amount, status, payout, tax, created_at
                FROM taixiu_bets WHERE session_id=? AND player_name=?
                """)) {
            statement.setLong(1, sessionId);
            statement.setString(2, playerName);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(readBet(result)) : Optional.empty();
            }
        }
    }

    public List<BetRecord> listBets(long sessionId, String status) throws SQLException {
        requireDbThread();
        String sql = """
                SELECT session_id, player_name, side, amount, status, payout, tax, created_at
                FROM taixiu_bets WHERE session_id=?
                """ + (status == null ? "" : " AND status=?") + " ORDER BY player_name COLLATE NOCASE";
        try (PreparedStatement statement = db.connection().prepareStatement(sql)) {
            statement.setLong(1, sessionId);
            if (status != null) {
                statement.setString(2, status);
            }
            try (ResultSet result = statement.executeQuery()) {
                List<BetRecord> bets = new ArrayList<>();
                while (result.next()) {
                    bets.add(readBet(result));
                }
                return List.copyOf(bets);
            }
        }
    }

    public List<BetRecord> listBetsInStatus(String status) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT session_id, player_name, side, amount, status, payout, tax, created_at
                FROM taixiu_bets WHERE status=? ORDER BY session_id, player_name COLLATE NOCASE
                """)) {
            statement.setString(1, status);
            try (ResultSet result = statement.executeQuery()) {
                List<BetRecord> bets = new ArrayList<>();
                while (result.next()) {
                    bets.add(readBet(result));
                }
                return List.copyOf(bets);
            }
        }
    }

    public boolean deletePendingBet(long sessionId, String playerName) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                DELETE FROM taixiu_bets WHERE session_id=? AND player_name=? AND status='PENDING'
                """)) {
            statement.setLong(1, sessionId);
            statement.setString(2, playerName);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean activatePendingBet(long sessionId, String playerName) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_bets SET status='ACTIVE'
                WHERE session_id=? AND player_name=? AND status='PENDING'
                """)) {
            statement.setLong(1, sessionId);
            statement.setString(2, playerName);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean resolveActiveBet(long sessionId, String playerName, boolean won,
                                    long payout, long tax) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_bets SET status=?, payout=?, tax=?
                WHERE session_id=? AND player_name=? AND status='ACTIVE'
                """)) {
            statement.setString(1, won ? "WON" : "LOST");
            statement.setLong(2, payout);
            statement.setLong(3, tax);
            statement.setLong(4, sessionId);
            statement.setString(5, playerName);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean markBetPaid(long sessionId, String playerName) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_bets SET status='PAID'
                WHERE session_id=? AND player_name=? AND status='WON'
                """)) {
            statement.setLong(1, sessionId);
            statement.setString(2, playerName);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean markBetRefunded(long sessionId, String playerName) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_bets SET status='REFUNDED'
                WHERE session_id=? AND player_name=? AND status='ACTIVE'
                """)) {
            statement.setLong(1, sessionId);
            statement.setString(2, playerName);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean renewOpenSession(long sessionId, long closesAt, long lockAt) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_sessions SET closes_at=?, lock_at=?
                WHERE id=? AND state='OPEN'
                """)) {
            statement.setLong(1, closesAt);
            statement.setLong(2, lockAt);
            statement.setLong(3, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean lockSession(long sessionId) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_sessions SET state='LOCKED'
                WHERE id=? AND state='OPEN'
                """)) {
            statement.setLong(1, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean recordSessionResult(long sessionId, ProvablyFair.Dice dice,
                                       boolean adminOverride, long resultedAt) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_sessions
                SET state='RESULTED', dice1=?, dice2=?, dice3=?, total=?, result=?,
                    admin_override=?, resulted_at=?
                WHERE id=? AND state IN ('OPEN', 'LOCKED')
                """)) {
            statement.setInt(1, dice.first());
            statement.setInt(2, dice.second());
            statement.setInt(3, dice.third());
            statement.setInt(4, dice.total());
            statement.setString(5, dice.outcome().name());
            statement.setInt(6, adminOverride ? 1 : 0);
            statement.setLong(7, resultedAt);
            statement.setLong(8, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean settleSession(long sessionId, long settledAt) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_sessions
                SET state='SETTLED', seed_revealed=seed, settled_at=?
                WHERE id=? AND state='RESULTED'
                """)) {
            statement.setLong(1, settledAt);
            statement.setLong(2, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean voidSession(long sessionId) throws SQLException {
        requireTransaction();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_sessions
                SET state='VOID'
                WHERE id=? AND state IN ('OPEN', 'LOCKED')
                """)) {
            statement.setLong(1, sessionId);
            return statement.executeUpdate() == 1;
        }
    }

    public Optional<String> setting(String key) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT value FROM taixiu_settings WHERE key=?")) {
            statement.setString(1, key);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(result.getString(1)) : Optional.empty();
            }
        }
    }

    public void setSetting(String key, String value) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO taixiu_settings(key, value) VALUES (?, ?)
                ON CONFLICT(key) DO UPDATE SET value=excluded.value
                """)) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.executeUpdate();
        }
    }

    public boolean deleteSetting(String key) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "DELETE FROM taixiu_settings WHERE key=?")) {
            statement.setString(1, key);
            return statement.executeUpdate() == 1;
        }
    }

    /** Di chuyển quỹ Tài Xỉu cũ sang server_bank một lần, có khóa idempotency. */
    public boolean migrateLegacyBankToServerBank() throws SQLException {
        requireDbThread();
        try (PreparedStatement marker = db.connection().prepareStatement(
                "SELECT value FROM taixiu_settings WHERE key='core_server_bank_migrated'")) {
            try (ResultSet result = marker.executeQuery()) {
                if (result.next()) {
                    return false;
                }
            }
        }

        long legacyBalance = 0;
        boolean legacyPresent = false;
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT balance FROM taixiu_bank WHERE id=1")) {
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    legacyBalance = result.getLong(1);
                    legacyPresent = true;
                }
            }
        } catch (SQLException missing) {
            return false;
        }

        if (legacyPresent) {
            var migrated = coreBank().setDecimalSync(
                    BigDecimal.valueOf(Math.max(0, legacyBalance)),
                    "MIGRATION_TAIXIU_BANK",
                    "taixiu:migration:server-bank:v1",
                    "system");
            if (!migrated.ok()) {
                throw new SQLException(migrated.error());
            }
        }
        try (PreparedStatement statement = db.connection().prepareStatement(
                "INSERT INTO taixiu_settings(key,value) VALUES ('core_server_bank_migrated','1') "
                        + "ON CONFLICT(key) DO UPDATE SET value='1'")) {
            statement.executeUpdate();
        }
        return legacyPresent;
    }

    public boolean initializeBankIfAbsent(long initialBalance, String actor,
                                          long createdAt) throws SQLException {
        requireTransaction();
        if (initialBalance < 0) {
            throw new IllegalArgumentException("Initial bank balance cannot be negative");
        }
        migrateLegacyBankToServerBank();
        BigDecimal current = coreBank().balanceDecimalSync();
        if (current.signum() != 0) {
            return false;
        }
        var result = coreBank().setDecimalSync(
                BigDecimal.valueOf(initialBalance), "INITIAL", "taixiu:bank:init", actor);
        if (!result.ok()) {
            throw new SQLException(result.error());
        }
        return true;
    }

    public long bankBalance() throws SQLException {
        requireDbThread();
        migrateLegacyBankToServerBank();
        BigDecimal balance = coreBank().balanceDecimalSync();
        try {
            return balance.setScale(0, java.math.RoundingMode.DOWN).longValueExact();
        } catch (ArithmeticException e) {
            throw new SQLException("Tai Xiu bank balance overflow", e);
        }
    }

    public long adjustBank(long delta, String reason, String ref,
                           String actor, long createdAt) throws SQLException {
        requireTransaction();
        migrateLegacyBankToServerBank();
        String idempotency = ref == null || ref.isBlank() ? null : ref;
        var result = coreBank().adjustDecimalSync(
                BigDecimal.valueOf(delta), reason, idempotency, actor);
        if (!result.ok()) {
            throw new SQLException(result.error());
        }
        try {
            return result.balance().setScale(0, java.math.RoundingMode.DOWN).longValueExact();
        } catch (ArithmeticException e) {
            throw new SQLException("Tai Xiu bank balance overflow", e);
        }
    }

    public void insertOutbox(OutboxDraft outbox) throws SQLException {
        requireTransaction();
        Objects.requireNonNull(outbox);
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO taixiu_outbox(
                    event_id, type, session_id, payload, created_at, next_attempt_at, status
                ) VALUES (?, ?, ?, ?, ?, ?, 'PENDING')
                """)) {
            statement.setString(1, outbox.eventId());
            statement.setString(2, outbox.type());
            setNullableLong(statement, 3, outbox.sessionId());
            statement.setString(4, outbox.payload());
            statement.setLong(5, outbox.createdAt());
            statement.setLong(6, outbox.nextAttemptAt());
            statement.executeUpdate();
        }
    }

    public List<OutboxRecord> listOutbox(String status, int limit) throws SQLException {
        requireDbThread();
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("Outbox limit must be in range 1..1000");
        }
        String sql = """
                SELECT id, event_id, type, session_id, payload, created_at, attempts,
                       next_attempt_at, status, last_error, sent_at
                FROM taixiu_outbox
                """ + (status == null ? "" : " WHERE status=?") + " ORDER BY id LIMIT ?";
        try (PreparedStatement statement = db.connection().prepareStatement(sql)) {
            int parameter = 1;
            if (status != null) {
                statement.setString(parameter++, status);
            }
            statement.setInt(parameter, limit);
            try (ResultSet result = statement.executeQuery()) {
                List<OutboxRecord> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(readOutbox(result));
                }
                return List.copyOf(rows);
            }
        }
    }

    public List<OutboxRecord> pendingOutbox(long now, int limit) throws SQLException {
        requireDbThread();
        if (limit < 1 || limit > 100) {
            throw new IllegalArgumentException("Pending outbox limit must be in range 1..100");
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT id, event_id, type, session_id, payload, created_at, attempts,
                       next_attempt_at, status, last_error, sent_at
                FROM taixiu_outbox
                WHERE status='PENDING' AND next_attempt_at<=?
                ORDER BY id LIMIT ?
                """)) {
            statement.setLong(1, now);
            statement.setInt(2, limit);
            try (ResultSet result = statement.executeQuery()) {
                List<OutboxRecord> rows = new ArrayList<>();
                while (result.next()) {
                    rows.add(readOutbox(result));
                }
                return List.copyOf(rows);
            }
        }
    }

    public boolean markOutboxSent(long id, long sentAt) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox SET status='SENT', sent_at=?, last_error=NULL
                WHERE id=? AND status='PENDING'
                """)) {
            statement.setLong(1, sentAt);
            statement.setLong(2, id);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean retryOutbox(long id, int attempts, long nextAttemptAt,
                               String safeError) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox
                SET attempts=?, next_attempt_at=?, last_error=?
                WHERE id=? AND status='PENDING'
                """)) {
            statement.setInt(1, attempts);
            statement.setLong(2, nextAttemptAt);
            statement.setString(3, safeError);
            statement.setLong(4, id);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean deferOutbox(long id, long nextAttemptAt, String safeError) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox SET next_attempt_at=?, last_error=?
                WHERE id=? AND status='PENDING'
                """)) {
            statement.setLong(1, nextAttemptAt);
            statement.setString(2, safeError);
            statement.setLong(3, id);
            return statement.executeUpdate() == 1;
        }
    }

    public boolean markOutboxDead(long id, int attempts, String safeError) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox SET status='DEAD', attempts=?, last_error=?
                WHERE id=? AND status='PENDING'
                """)) {
            statement.setInt(1, attempts);
            statement.setString(2, safeError);
            statement.setLong(3, id);
            return statement.executeUpdate() == 1;
        }
    }

    public int retryDeadOutbox(long now) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox
                SET status='PENDING', attempts=0, next_attempt_at=?, last_error=NULL
                WHERE status='DEAD'
                """)) {
            statement.setLong(1, now);
            return statement.executeUpdate();
        }
    }

    public int cleanupSentOutbox(long sentBefore) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                DELETE FROM taixiu_outbox WHERE status='SENT' AND sent_at<?
                """)) {
            statement.setLong(1, sentBefore);
            return statement.executeUpdate();
        }
    }

    public int failOldestPendingOutbox(int maxPending) throws SQLException {
        requireDbThread();
        if (maxPending < 1) {
            throw new IllegalArgumentException("maxPending must be positive");
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                UPDATE taixiu_outbox
                SET status='DEAD', last_error='pending limit exceeded'
                WHERE id IN (
                    SELECT id FROM taixiu_outbox WHERE status='PENDING'
                    ORDER BY id LIMIT max(0, (SELECT COUNT(*) FROM taixiu_outbox
                                              WHERE status='PENDING') - ?)
                )
                """)) {
            statement.setInt(1, maxPending);
            return statement.executeUpdate();
        }
    }

    public int outboxCount(String status) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM taixiu_outbox WHERE status=?")) {
            statement.setString(1, status);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }

    public long dailyNetLoss(long settledSince) throws SQLException {
        requireDbThread();
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT COALESCE(SUM(b.amount - b.payout), 0)
                FROM taixiu_bets b
                JOIN taixiu_sessions s ON s.id=b.session_id
                WHERE s.state='SETTLED' AND s.settled_at>=?
                  AND b.status IN ('PAID', 'LOST')
                """)) {
            statement.setLong(1, settledSince);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new SQLException("Could not read daily Tai Xiu loss");
                }
                return result.getLong(1);
            }
        }
    }

    public RecoveryLookup findEconomyTransaction(String idempotencyKey) {
        requireDbThread();
        Objects.requireNonNull(idempotencyKey);
        if (idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency key cannot be blank");
        }
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT player_name, amount, balance_after, created_at
                FROM transactions WHERE idempotency_key=?
                """)) {
            statement.setString(1, idempotencyKey);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return new RecoveryLookup(LookupStatus.NOT_FOUND, null, null);
                }
                EconomyTransaction transaction = new EconomyTransaction(
                        result.getString(1), result.getInt(2),
                        result.getInt(3), result.getLong(4));
                return new RecoveryLookup(LookupStatus.FOUND, transaction, null);
            }
        } catch (SQLException e) {
            return new RecoveryLookup(LookupStatus.ERROR, null, e);
        }
    }

    private void insertBankLog(long delta, long balanceAfter, String reason,
                               String ref, String actor, long createdAt) throws SQLException {
        try (PreparedStatement statement = db.connection().prepareStatement("""
                INSERT INTO taixiu_bank_log(delta, balance_after, reason, ref, actor, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            statement.setLong(1, delta);
            statement.setLong(2, balanceAfter);
            statement.setString(3, reason);
            statement.setString(4, ref);
            statement.setString(5, actor);
            statement.setLong(6, createdAt);
            statement.executeUpdate();
        }
    }

    private static SessionRecord readSession(ResultSet result) throws SQLException {
        return new SessionRecord(
                result.getLong("id"),
                result.getString("state"),
                result.getString("seed"),
                result.getString("seed_hash"),
                result.getString("seed_revealed"),
                nullableInt(result, "dice1"),
                nullableInt(result, "dice2"),
                nullableInt(result, "dice3"),
                nullableInt(result, "total"),
                result.getString("result"),
                result.getInt("admin_override") != 0,
                result.getLong("created_at"),
                result.getLong("closes_at"),
                result.getLong("lock_at"),
                nullableLong(result, "resulted_at"),
                nullableLong(result, "settled_at"));
    }

    private static BetRecord readBet(ResultSet result) throws SQLException {
        return new BetRecord(
                result.getLong("session_id"),
                result.getString("player_name"),
                result.getString("side"),
                result.getLong("amount"),
                result.getString("status"),
                result.getLong("payout"),
                result.getLong("tax"),
                result.getLong("created_at"));
    }

    private static OutboxRecord readOutbox(ResultSet result) throws SQLException {
        return new OutboxRecord(
                result.getLong("id"),
                result.getString("event_id"),
                result.getString("type"),
                nullableLong(result, "session_id"),
                result.getString("payload"),
                result.getLong("created_at"),
                result.getInt("attempts"),
                result.getLong("next_attempt_at"),
                result.getString("status"),
                result.getString("last_error"),
                nullableLong(result, "sent_at"));
    }

    private static Integer nullableInt(ResultSet result, String column) throws SQLException {
        int value = result.getInt(column);
        return result.wasNull() ? null : value;
    }

    private static Long nullableLong(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static void setNullableLong(PreparedStatement statement, int index, Long value)
            throws SQLException {
        if (value == null) {
            statement.setNull(index, java.sql.Types.BIGINT);
        } else {
            statement.setLong(index, value);
        }
    }

    private void requireDbThread() {
        if (!db.isReady() || !db.onDbThread()) {
            throw new IllegalStateException("Tai Xiu repository must run on the ready DB thread");
        }
    }

    private void requireTransaction() throws SQLException {
        requireDbThread();
        if (db.connection().getAutoCommit()) {
            throw new IllegalStateException("Tai Xiu ledger/outbox writes require inTransaction");
        }
    }
}
