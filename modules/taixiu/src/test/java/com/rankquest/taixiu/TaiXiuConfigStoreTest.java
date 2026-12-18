package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaiXiuConfigStoreTest {

    @Test
    void taoConfigMacDinh(@TempDir Path dir) {
        TaiXiuConfigStore store = new TaiXiuConfigStore(dir.resolve("rankquest/taixiu"));

        TaiXiuConfig config = store.load();

        assertTrue(Files.exists(store.file()));
        assertTrue(config.enabled);
        assertEquals("Asia/Ho_Chi_Minh", config.timezone);
        assertEquals(60, config.session.durationSeconds);
        assertEquals(15, config.session.nextSessionDelaySeconds);
        assertEquals(5, config.session.lockBeforeEndSeconds);
        assertEquals(100, config.bet.min);
        assertEquals(1_000_000, config.bet.max);
        assertEquals(0, config.rules.taxPercent); // mac dinh 0: thue do Core TaxService lo
        assertEquals(10_000_000L, config.bank.initial);
        assertEquals(5_000_000L, config.limits.alertBet);
    }

    @Test
    void docConfigVaReload(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("config.json");
        Files.writeString(file, """
                {
                  "enabled": false,
                  "timezone": "UTC",
                  "session": {"durationSeconds": 120},
                  "bet": {"min": 250, "max": 5000},
                  "rules": {"taxPercent": 12, "taxBypass": [" Jok ", "jok", "Alice"]},
                  "bank": {"initial": 9000},
                  "limits": {"dailyLossLimit": 10000}
                }
                """, StandardCharsets.UTF_8);
        TaiXiuConfigStore store = new TaiXiuConfigStore(configDir);

        TaiXiuConfig loaded = store.load();
        assertFalse(loaded.enabled);
        assertEquals(120, loaded.session.durationSeconds);
        assertEquals(5, loaded.session.lockBeforeEndSeconds);
        assertEquals(250, loaded.bet.min);
        assertEquals(5_000, loaded.bet.max);
        assertEquals(java.util.List.of("jok", "alice"), loaded.rules.taxBypass);

        Files.writeString(file, "{\"bet\":{\"min\":300,\"max\":6000}}", StandardCharsets.UTF_8);
        assertEquals(300, store.reload().bet.min);
        assertEquals(60, store.current().session.durationSeconds);
        assertEquals(15, store.current().session.nextSessionDelaySeconds);
    }

    @Test
    void configSaiDuocBackupVaDungMacDinh(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("config.json");
        Files.writeString(file, "{\"rules\":{\"taxPercent\":101}}", StandardCharsets.UTF_8);
        TaiXiuConfigStore store = new TaiXiuConfigStore(configDir);

        TaiXiuConfig loaded = store.load();

        assertEquals(0, loaded.rules.taxPercent);
        try (var files = Files.list(configDir)) {
            assertTrue(files.anyMatch(path ->
                    path.getFileName().toString().startsWith("config.broken-")));
        }
        assertTrue(Files.exists(file));
    }
}
