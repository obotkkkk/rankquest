package com.rankquest.taixiu;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaiXiuRepositoryTest {

    private static final String SEED =
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
    private static final String SEED_HASH =
            "6c86c6aac5fb24bcf5d9939cb7d7d5645ce39418f449e03b262dd4fa14b4b92b";

    @Test
    void migrationAdditiveIdempotentVaTaoDuBang(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = new TaiXiuRepository(db);
            int coreSchemaVersion = db.sync(db::version);
            repository.registerMigrations();

            int version = repository.inTransaction(repository::moduleSchemaVersion);
            assertEquals(1, version);
            assertEquals(6, repository.inTransaction(() -> countFeatureTables(db)));
            assertEquals(coreSchemaVersion, db.sync(db::version));

            repository.registerMigrations();
            assertEquals(1, repository.inTransaction(repository::moduleSchemaVersion));
            assertEquals(6, repository.inTransaction(() -> countFeatureTables(db)));
            assertEquals(coreSchemaVersion, db.sync(db::version));
        } finally {
            db.close();
        }
    }

    @Test
    void migrationTaixiuBankKhongLap(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "INSERT INTO taixiu_bank(id,balance) VALUES(1,12345)")) {
                    ps.executeUpdate();
                }
                return null;
            });

            assertTrue(db.sync(repository::migrateLegacyBankToServerBank));
            assertFalse(db.sync(repository::migrateLegacyBankToServerBank));
            assertEquals(12345, db.sync(() -> scalarInt(db,
                    "SELECT CAST(balance_decimal AS INTEGER) FROM server_bank WHERE id=1")));
            assertEquals(1, db.sync(() -> scalarInt(db,
                    "SELECT COUNT(*) FROM server_bank_transaction "
                            + "WHERE idempotency_key='taixiu:migration:server-bank:v1'")));
        } finally {
            db.close();
        }
    }

    @Test
    void jdbcRepositoryPersistsFeatureRowsAndBankLedger(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            long sessionId = repository.inTransaction(() -> {
                assertTrue(repository.initializeBankIfAbsent(10_000, "system", 100));
                assertFalse(repository.initializeBankIfAbsent(20_000, "system", 101));
                long id = repository.insertSession(
                        new TaiXiuRepository.SessionDraft("OPEN", SEED, SEED_HASH, 100, 160, 155));
                repository.insertBet(new TaiXiuRepository.BetDraft(
                        id, "Jok", "TAI", 250, "ACTIVE", 110));
                repository.setSetting("state", "off");
                repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                        "event-1", "session.opened", id, "{\"eventId\":\"event-1\"}", 120, 120));
                assertEquals(9_900, repository.adjustBank(-100, "BET", "session:" + id, "Jok", 130));
                return id;
            });

            repository.inTransaction(() -> {
                var session = repository.findSession(sessionId).orElseThrow();
                assertEquals("OPEN", session.state());
                assertEquals(SEED, session.seed());
                assertEquals(SEED_HASH, session.seedHash());
                assertEquals(100, session.createdAt());
                assertTrue(session.dice1() == null);

                var bet = repository.findBet(sessionId, "jOK").orElseThrow();
                assertEquals("Jok", bet.playerName());
                assertEquals(250, bet.amount());
                assertEquals("ACTIVE", bet.status());
                assertEquals(1, repository.listBets(sessionId, "ACTIVE").size());
                assertEquals("off", repository.setting("state").orElseThrow());
                assertEquals(9_900, repository.bankBalance());

                var outbox = repository.listOutbox("PENDING", 10).getFirst();
                assertEquals("event-1", outbox.eventId());
                assertEquals("PENDING", outbox.status());
                assertEquals(sessionId, outbox.sessionId());
                assertEquals(0, outbox.attempts());
                assertEquals(2, scalarInt(db,
                        "SELECT COUNT(*) FROM server_bank_log"));
                return null;
            });
        } finally {
            db.close();
        }
    }

    @Test
    void sessionHistoryAndNumbersPersistAcrossDatabaseRestart(@TempDir Path dir)
            throws Exception {
        Path configDir = dir.resolve("rankquest");
        DatabaseManager firstDb = new DatabaseManager(configDir);
        firstDb.init();
        long firstSessionId;
        try {
            TaiXiuRepository repository = readyRepository(firstDb);
            firstSessionId = firstDb.sync(() -> repository.inTransaction(() ->
                    repository.insertSession(new TaiXiuRepository.SessionDraft(
                            "OPEN", SEED, SEED_HASH, 100, 160, 155))));
        } finally {
            firstDb.close();
        }

        DatabaseManager restartedDb = new DatabaseManager(configDir);
        restartedDb.init();
        try {
            TaiXiuRepository repository = readyRepository(restartedDb);
            assertEquals(firstSessionId, restartedDb.sync(() ->
                    repository.latestSession().orElseThrow().id()));

            long nextSessionId = restartedDb.sync(() -> repository.inTransaction(() ->
                    repository.insertSession(new TaiXiuRepository.SessionDraft(
                            "OPEN", SEED, SEED_HASH, 200, 260, 255))));
            assertEquals(firstSessionId + 1, nextSessionId);
            assertEquals(2, restartedDb.sync(() -> repository.recentSessions(20).size()));
        } finally {
            restartedDb.close();
        }
    }

    @Test
    void transactionRollbackUndoesBankAndSettingsWrites(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);
            db.sync(() -> {
                assertThrows(IllegalStateException.class,
                        () -> repository.initializeBankIfAbsent(1_000, "system", 1));
                return null;
            });

            assertThrows(SQLException.class, () -> repository.inTransaction(() -> {
                repository.initializeBankIfAbsent(1_000, "system", 1);
                repository.setSetting("state", "off");
                repository.insertOutbox(new TaiXiuRepository.OutboxDraft(
                        "rolled-back", "session.opened", null, "{}", 1, 1));
                throw new SQLException("rollback-test");
            }));

            repository.inTransaction(() -> {
                assertTrue(repository.setting("state").isEmpty());
                assertEquals(0, scalarInt(db, "SELECT COUNT(*) FROM taixiu_bank"));
                assertEquals(0, scalarInt(db, "SELECT COUNT(*) FROM taixiu_bank_log"));
                assertEquals(0, scalarInt(db, "SELECT COUNT(*) FROM taixiu_outbox"));
                return null;
            });
        } finally {
            db.close();
        }
    }

    @Test
    void recoveryLookupPhanBietFoundNotFoundVaError(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        try {
            TaiXiuRepository repository = readyRepository(db);

            var missing = repository.inTransaction(
                    () -> repository.findEconomyTransaction("taixiu:bet:1:jok"));
            assertEquals(TaiXiuRepository.LookupStatus.NOT_FOUND, missing.status());
            assertTrue(missing.transaction() == null);
            assertTrue(missing.error() == null);

            repository.inTransaction(() -> {
                try (PreparedStatement statement = db.connection().prepareStatement("""
                        INSERT INTO transactions(
                            player_name, amount, balance_after, reason, idempotency_key, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?)
                        """)) {
                    statement.setString(1, "Jok");
                    statement.setInt(2, -250);
                    statement.setInt(3, 750);
                    statement.setString(4, "taixiu.bet");
                    statement.setString(5, "taixiu:bet:1:jok");
                    statement.setLong(6, 200);
                    statement.executeUpdate();
                }
                return null;
            });

            var found = repository.inTransaction(
                    () -> repository.findEconomyTransaction("taixiu:bet:1:jok"));
            assertEquals(TaiXiuRepository.LookupStatus.FOUND, found.status());
            assertEquals("Jok", found.transaction().playerName());
            assertEquals(-250, found.transaction().amount());
            assertEquals(750, found.transaction().balanceAfter());
            assertEquals(200, found.transaction().createdAt());
            assertEquals(1, repository.inTransaction(
                    () -> scalarInt(db, "SELECT COUNT(*) FROM transactions")));

            repository.inTransaction(() -> {
                try (var statement = db.connection().createStatement()) {
                    statement.execute("DROP TABLE transactions");
                }
                return null;
            });
            var error = repository.inTransaction(
                    () -> repository.findEconomyTransaction("taixiu:bet:1:jok"));
            assertEquals(TaiXiuRepository.LookupStatus.ERROR, error.status());
            assertNotNull(error.error());
            assertFalse(error.error().getMessage().isBlank());
        } finally {
            db.close();
        }
    }

    private static TaiXiuRepository readyRepository(DatabaseManager db) throws Exception {
        TaiXiuRepository repository = new TaiXiuRepository(db);
        repository.registerMigrations();
        assertEquals(1, repository.inTransaction(repository::moduleSchemaVersion));
        return repository;
    }

    private static int countFeatureTables(DatabaseManager db) throws Exception {
        try (var statement = db.connection().createStatement();
             var result = statement.executeQuery("""
                     SELECT COUNT(*) FROM sqlite_master
                     WHERE type='table' AND name IN (
                         'taixiu_sessions', 'taixiu_bets', 'taixiu_bank',
                         'taixiu_bank_log', 'taixiu_settings', 'taixiu_outbox'
                     )
                     """)) {
            return result.next() ? result.getInt(1) : 0;
        }
    }

    private static int scalarInt(DatabaseManager db, String sql) throws SQLException {
        try (var statement = db.connection().createStatement();
             var result = statement.executeQuery(sql)) {
            return result.next() ? result.getInt(1) : -1;
        }
    }
}
