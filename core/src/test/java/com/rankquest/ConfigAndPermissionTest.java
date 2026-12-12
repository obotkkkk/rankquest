package com.rankquest;

import com.rankquest.config.ConfigManager;
import com.rankquest.permission.PermissionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigAndPermissionTest {

    @Test
    void taoConfigMacDinh(@TempDir Path dir) {
        ConfigManager cfg = new ConfigManager(dir.resolve("rankquest"));
        cfg.load();
        assertTrue(Files.exists(cfg.file()), "config.json phai duoc tao");
        assertEquals(0, cfg.adminCount());
        assertEquals(0, cfg.botCount());
    }

    @Test
    void docConfigVaChuanHoaTen(@TempDir Path dir) throws IOException {
        Path configDir = dir.resolve("rankquest");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"bot\":{\"ds_bot\":[\"Bot1\"]},"
                        + "\"admin\":{\"ten_admin\":[\"TestAdmin\",\"  Jok  \",\"testadmin\"]}}",
                StandardCharsets.UTF_8);

        ConfigManager cfg = new ConfigManager(configDir);
        cfg.load();

        assertEquals(2, cfg.adminCount(), "trung ten (khac hoa/thuong) phai gop lai");
        assertEquals(1, cfg.botCount());
        assertTrue(cfg.isAdminName("testadmin"));
        assertTrue(cfg.isAdminName("TeStAdMiN"));
        assertTrue(cfg.isAdminName("jok"), "ten phai duoc trim + lowercase");
        assertFalse(cfg.isAdminName("player1"));
        assertTrue(cfg.isBotName("bot1"));
    }

    @Test
    void configLoiThiDungMacDinhVaBackup(@TempDir Path dir) throws IOException {
        Path configDir = dir.resolve("rankquest");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"), "{ day khong phai json", StandardCharsets.UTF_8);

        ConfigManager cfg = new ConfigManager(configDir);
        cfg.load();

        assertEquals(0, cfg.adminCount());
        try (var files = Files.list(configDir)) {
            assertTrue(files.anyMatch(p -> p.getFileName().toString().startsWith("config.broken-")),
                    "config loi phai duoc backup");
        }
    }

    @Test
    void permissionAdminBotConsole(@TempDir Path dir) throws IOException {
        Path configDir = dir.resolve("rankquest");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"bot\":{\"ds_bot\":[\"Bot1\"]},\"admin\":{\"ten_admin\":[\"Jok\"]}}",
                StandardCharsets.UTF_8);

        ConfigManager cfg = new ConfigManager(configDir);
        cfg.load();
        PermissionManager perm = new PermissionManager(cfg);

        assertTrue(perm.isAdmin("jok"));
        assertFalse(perm.isAdmin("player1"), "OP/player thuong khong phai admin RankQuest");
        assertTrue(perm.isAdminOrConsole("player1", true), "console luon duoc phep");
        assertFalse(perm.isAdminOrConsole("player1", false));
        assertTrue(perm.isBot("BOT1"));
        assertFalse(perm.canParticipate("Bot1"), "bot khong duoc tham gia quest/TOP");
        assertTrue(perm.canParticipate("player1"));
    }

    @Test
    void economyStrictIdempotencyMacDinhTat(@TempDir Path dir) throws IOException {
        Path configDir = dir.resolve("rankquest");
        Files.createDirectories(configDir);
        Files.writeString(configDir.resolve("config.json"),
                "{\"bot\":{\"ds_bot\":[]},\"admin\":{\"ten_admin\":[]}}",
                StandardCharsets.UTF_8);

        ConfigManager cfg = new ConfigManager(configDir);
        cfg.load();
        assertFalse(cfg.strictIdempotency());
    }
}
