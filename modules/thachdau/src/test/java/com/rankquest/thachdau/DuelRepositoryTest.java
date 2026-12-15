package com.rankquest.thachdau;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelRepositoryTest {

    private static final long NOW = 1_700_000_000_000L;

    private static DuelRepository ready(Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        repository.registerMigrations();
        db.sync(() -> null);
        return repository;
    }

    @Test
    void migrationAdditiveVaIdempotent(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        int coreVersion = db.sync(db::version);

        repository.registerMigrations();
        assertEquals(1, db.sync(repository::moduleSchemaVersion));
        assertEquals(2, db.sync(() -> countModuleTables(db)));
        assertEquals(coreVersion, db.sync(db::version), "migration module khong doi schema core");

        repository.registerMigrations();
        assertEquals(1, db.sync(repository::moduleSchemaVersion), "chay lai khong tang version");
        assertEquals(2, db.sync(() -> countModuleTables(db)));
        assertTrue(repository.schemaReady());
    }

    @Test
    void migrationLoiThiSchemaChuaReady(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        db.registerModuleMigrations(DuelRepository.MODULE_ID, List.<String[]>of(
                new String[]{"CREATE TABLE thachdau_duels("}));
        db.sync(() -> null);

        assertEquals(0, db.sync(repository::moduleSchemaVersion));
        assertFalse(repository.schemaReady(), "migration loi -> module phai coi nhu DONG");
    }

    @Test
    void insertVaChuyenTrangThaiCoDieuKien(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);

        long id = repository.inTransaction(() -> {
            long duelId = repository.insertDuel("An", "Binh", 1000, NOW);
            DuelRow staking = repository.findDuel(duelId).orElseThrow();
            assertEquals(DuelState.STAKING, staking.state());
            assertEquals(0L, staking.stakeA());
            assertFalse(repository.activate(duelId, NOW, NOW + 60_000),
                    "chua du ca hai ben cuoc thi chua ACTIVE");

            assertTrue(repository.markStake(duelId, DuelSide.A, 1000));
            assertFalse(repository.markStake(duelId, DuelSide.A, 1000), "khong ghi cuoc hai lan");
            assertTrue(repository.markStake(duelId, DuelSide.B, 1000));
            assertTrue(repository.activate(duelId, NOW, NOW + 60_000));
            assertFalse(repository.activate(duelId, NOW, NOW + 60_000), "chi ACTIVE mot lan");

            DuelRow active = repository.findDuel(duelId).orElseThrow();
            assertEquals(DuelState.ACTIVE, active.state());
            assertEquals(2000L, active.totalStake());
            assertEquals(NOW + 60_000, active.endsAt());

            assertTrue(repository.finish(duelId, "An", "Binh", "tu vong", 100, 1900, NOW + 5_000));
            assertFalse(repository.finish(duelId, "An", "Binh", "tu vong", 100, 1900, NOW + 5_000));
            DuelRow finished = repository.findDuel(duelId).orElseThrow();
            assertEquals(DuelState.FINISHED, finished.state());
            assertEquals(1900L, finished.prize());
            assertEquals("An", finished.winner());
            return duelId;
        });

        assertTrue(id > 0);
    }

    @Test
    void tranDangMoVaTranKhongConMo(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);

        repository.inTransaction(() -> {
            long id = repository.insertDuel("An", "Binh", 500, NOW);
            assertTrue(repository.openDuelOf("an").isPresent(), "so khop ten khong phan biet hoa thuong");
            assertTrue(repository.openDuelOf("BINH").isPresent());
            assertTrue(repository.openDuelOf("Cuong").isEmpty());
            assertEquals(1, repository.incompleteDuels().size());

            repository.markStake(id, DuelSide.A, 500);
            repository.markStake(id, DuelSide.B, 500);
            repository.activate(id, NOW, NOW + 1_000);
            assertEquals(1, repository.incompleteDuels().size());

            assertTrue(repository.markDraw(id, "test", NOW + 10), "tran ACTIVE thi chot hoa");
            assertTrue(repository.openDuelOf("An").isEmpty());
            assertEquals(0, repository.incompleteDuels().size());
            return null;
        });
    }

    @Test
    void caiDatModuleMacDinhOnVaGhiNho(@TempDir Path dir) throws Exception {
        DuelRepository repository = ready(dir);

        repository.inTransaction(() -> {
            assertTrue(repository.moduleStateOn(), "chua co dong nao -> ON");
            repository.setModuleState(false, NOW);
            assertFalse(repository.moduleStateOn());
            repository.setModuleState(true, NOW + 1);
            assertTrue(repository.moduleStateOn());
            return null;
        });
    }

    @Test
    void traCuuGiaoDichTriState(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        DuelRepository repository = new DuelRepository(db);
        repository.registerMigrations();
        db.sync(() -> null);
        com.rankquest.economy.EconomyManager economy = new com.rankquest.economy.EconomyManager(db);

        db.sync(() -> {
            economy.addDirect("An", 5_000, "test", "idem-1", "test");
            DuelRepository.RecoveryLookup found = repository.findEconomyTransaction("idem-1");
            assertEquals(DuelRepository.LookupStatus.FOUND, found.status());
            assertNotNull(found.transaction());
            assertEquals(5_000, found.transaction().amount());
            assertTrue("An".equalsIgnoreCase(found.transaction().player()),
                    "economy luu ten da chuan hoa: " + found.transaction().player());

            assertEquals(DuelRepository.LookupStatus.NOT_FOUND,
                    repository.findEconomyTransaction("idem-khong-ton-tai").status());
            return null;
        });
    }

    private static int countModuleTables(DatabaseManager db) throws Exception {
        try (PreparedStatement statement = db.connection().prepareStatement("""
                SELECT COUNT(*) FROM sqlite_master
                WHERE type='table' AND name IN ('thachdau_duels', 'thachdau_settings')
                """)) {
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : 0;
            }
        }
    }
}
