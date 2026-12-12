package com.rankquest;

import com.rankquest.api.Perks;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyModuleSimulationTest {

    @Test
    void moPhongApiVaKeyMaModuleCuDung(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        EconomyManager economy = new EconomyManager(db);

        EconomyManager.Result reward = economy.addSync(
                "LegacyQuest", 50, "quest.reward",
                "quest:2026-12-12:move:legacyquest", "system");
        assertTrue(reward.ok());
        assertEquals(50, reward.balance());

        EconomyManager.Result replay = economy.addSync(
                "LegacyQuest", 50, "quest.reward",
                "quest:2026-12-12:move:legacyquest", "system");
        assertEquals(50, replay.balance());
        assertEquals(50, economy.balanceSync("LegacyQuest"));

        EconomyManager.Result penalty = economy.subtractSync(
                "LegacyQuest", 200, "quest.penalty",
                "penalty:2026-12-12:move:legacyquest", "system");
        assertFalse(penalty.ok());
        assertEquals(50, economy.balanceSync("LegacyQuest"));

        economy.setSync("TopOne", 100, "test", null, "test");
        economy.setSync("TopTwo", 20, "test", null, "test");
        EconomyManager.Result transfer = economy.transferSync(
                "TopOne", "TopTwo", 25, "top.transfer", "server");
        assertTrue(transfer.ok());
        assertEquals(75, economy.balanceSync("TopOne"));
        assertEquals(45, economy.balanceSync("TopTwo"));

        RankQuestAPI.setPerkProvider(name -> new Perks(2, 1, 10));
        RankQuestAPI.setRankLineProvider(name -> "§6LegacyRank");
        RankQuestAPI.setAbilityProvider(name -> List.of("legacy.ability"));
        assertEquals(2, RankQuestAPI.perks("LegacyQuest").questSlots());
        assertEquals("§6LegacyRank", RankQuestAPI.rankLine("LegacyQuest"));
        assertEquals(List.of("legacy.ability"), RankQuestAPI.abilities("LegacyQuest"));

        db.audit("LegacyQuest", "quest.reload", null, null, "DENIED");
        db.audit("LegacyQuest", "quest.reload", null, null, "DENIED");
        db.close();
    }

    @Test
    void docDBThatTrenBanSaoKhongLamDoiDuLieu(@TempDir Path dir) throws Exception {
        Path source = Path.of("/workspaces/rankquest/rankquest.db");
        if (!Files.exists(source)) {
            return;
        }

        Path copyDir = dir.resolve("rankquest");
        Files.createDirectories(copyDir);
        Path copy = copyDir.resolve("rankquest.db");

        try (Connection sourceDb = DriverManager.getConnection(
                "jdbc:sqlite:" + source.toAbsolutePath());
             var st = sourceDb.createStatement()) {
            st.execute("PRAGMA wal_checkpoint(FULL)");
        }
        Files.copy(source, copy);

        String[] oldTables = {
                "players", "points_balance", "transactions", "economy_history",
                "player_ranks", "player_stats", "daily_quests", "daily_quest_takes",
                "player_quests", "quest_cancels", "top_awards", "top_holders",
                "tickets", "truyna_state"
        };
        long[] countsBefore = new long[oldTables.length];
        try (Connection conn = DriverManager.getConnection(
                "jdbc:sqlite:" + copy.toAbsolutePath())) {
            for (int i = 0; i < oldTables.length; i++) {
                try (var st = conn.createStatement();
                     var rs = st.executeQuery("SELECT COUNT(*) FROM " + oldTables[i])) {
                    countsBefore[i] = rs.next() ? rs.getLong(1) : -1;
                } catch (Exception ignored) {
                    countsBefore[i] = -1;
                }
            }
        }
        long balanceBefore;
        try (Connection conn = DriverManager.getConnection(
                "jdbc:sqlite:" + copy.toAbsolutePath());
             var st = conn.createStatement();
             var rs = st.executeQuery("SELECT COALESCE(SUM(balance),0) FROM points_balance")) {
            balanceBefore = rs.next() ? rs.getLong(1) : -1L;
        }

        DatabaseManager db = new DatabaseManager(copyDir);
        db.init();
        assertTrue(db.isReady());
        assertEquals(9, db.version());

        long balanceAfter;
        long[] countsAfter = new long[oldTables.length];
        try (Connection conn = DriverManager.getConnection(
                "jdbc:sqlite:" + copy.toAbsolutePath())) {
            for (int i = 0; i < oldTables.length; i++) {
                try (var st = conn.createStatement();
                     var rs = st.executeQuery("SELECT COUNT(*) FROM " + oldTables[i])) {
                    countsAfter[i] = rs.next() ? rs.getLong(1) : -1;
                } catch (Exception ignored) {
                    countsAfter[i] = -1;
                }
            }
            try (var st = conn.createStatement();
                 var rs = st.executeQuery("SELECT COALESCE(SUM(balance),0) FROM points_balance")) {
                balanceAfter = rs.next() ? rs.getLong(1) : -1L;
            }
        }

        assertEquals(balanceBefore, balanceAfter);
        assertTrue(java.util.Arrays.equals(countsBefore, countsAfter));
        db.close();
    }
}
