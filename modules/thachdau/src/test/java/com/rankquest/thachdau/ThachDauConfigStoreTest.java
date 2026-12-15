package com.rankquest.thachdau;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThachDauConfigStoreTest {

    @Test
    void taoFileMacDinhKhiChuaCo(@TempDir Path dir) throws Exception {
        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertTrue(Files.exists(store.file()));
        assertTrue(config.enabled);
        assertEquals(60, config.request.timeoutSeconds);
        assertEquals(30, config.request.cooldownSeconds);
        assertEquals(60, config.duel.durationMinutes);
        assertEquals(5, config.duel.feePercent);
        assertEquals(100L, config.duel.minAmount);
        assertEquals(1_000_000L, config.duel.maxAmount);
        assertTrue(config.duel.loseOnTotemPop);
        assertFalse(config.duel.broadcastResult);
        assertEquals("minecraft:block.note_block.pling", config.sounds.request.id);
        assertEquals(0.5f, config.sounds.lose.volume, 0.0001f);
        assertNull(config.sounds.broadcast);
        assertEquals(0, backups(dir, "config.bak-").size(), "file moi tao thi khong can backup");
    }

    @Test
    void docFileCoSanVaNapLai(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {
                  "enabled": false,
                  "request": { "timeoutSeconds": 120 },
                  "duel": { "feePercent": 10 }
                }
                """, StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertFalse(config.enabled);
        assertEquals(120, config.request.timeoutSeconds);
        assertEquals(30, config.request.cooldownSeconds);
        assertEquals(10, config.duel.feePercent);
        assertEquals(60, config.duel.durationMinutes);
        assertEquals(List.of(), store.lastChanges(), "file hop le thi khong sua gi");

        Files.writeString(file, """
                {
                  "enabled": true,
                  "request": { "timeoutSeconds": 45, "cooldownSeconds": 5 },
                  "duel": { "durationMinutes": 15, "minAmount": 500 }
                }
                """, StandardCharsets.UTF_8);
        ThachDauConfig reloaded = store.reload();
        assertTrue(reloaded.enabled);
        assertEquals(45, reloaded.request.timeoutSeconds);
        assertEquals(5, reloaded.request.cooldownSeconds);
        assertEquals(15, reloaded.duel.durationMinutes);
        assertEquals(500L, reloaded.duel.minAmount);
    }

    @Test
    void fileLoiDuocBackupVaDungMacDinh(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{ day khong phai json", StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertEquals(60, config.request.timeoutSeconds);
        assertEquals(1, backups(dir, "config.broken-").size(), "phai co file backup");
        assertTrue(Files.readString(file, StandardCharsets.UTF_8).contains("timeoutSeconds"),
                "config phai duoc ghi lai mac dinh");
    }

    @Test
    void suaGiaTriNgoaiKhoangCoBackupVaGiuKhoaLa(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {
                  "duel": { "durationMinutes": 0, "feePercent": 150, "minAmount": 0, "maxAmount": 5 },
                  "request": { "timeoutSeconds": 0, "cooldownSeconds": 99999 },
                  "customKey": { "ghiChu": "admin tu them", "so": 42 },
                  "anotherKey": [1, 2, 3]
                }
                """, StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertEquals(60, config.request.timeoutSeconds, "0 -> mac dinh");
        assertEquals(3600, config.request.cooldownSeconds, "qua lon -> kep tran");
        assertEquals(60, config.duel.durationMinutes);
        assertEquals(100, config.duel.feePercent);
        assertEquals(100L, config.duel.minAmount);
        assertEquals(100L, config.duel.maxAmount, "max < min -> bang min");

        List<Path> backups = backups(dir, "config.bak-");
        assertEquals(1, backups.size(), "chi tao mot ban sao truoc khi sua");
        String backupText = Files.readString(backups.get(0), StandardCharsets.UTF_8);
        assertTrue(backupText.contains("\"feePercent\": 150"), "ban sao phai la noi dung goc");

        JsonObject written = JsonParser.parseString(
                Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(100, written.getAsJsonObject("duel").get("feePercent").getAsInt());
        assertEquals("admin tu them",
                written.getAsJsonObject("customKey").get("ghiChu").getAsString(),
                "khoa la phai duoc giu nguyen");
        assertEquals(3, written.getAsJsonArray("anotherKey").size());

        List<String> changes = store.lastChanges();
        assertTrue(changes.stream().anyMatch(c -> c.contains("duel.feePercent")
                && c.contains("150") && c.contains("100")), "log phai co ten truong, cu -> moi");
        assertTrue(changes.stream().anyMatch(c -> c.contains("request.cooldownSeconds")));
    }

    @Test
    void khongGhiLaiFileKhiKhongCoThayDoi(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        ThachDauConfig defaults = new ThachDauConfig();
        defaults.normalize();
        String valid = new com.google.gson.GsonBuilder().setPrettyPrinting().create()
                .toJson(defaults);
        Files.writeString(file, valid, StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        store.load();

        assertEquals(valid, Files.readString(file, StandardCharsets.UTF_8),
                "khong co thay doi thi khong ghi lai (noi dung giu nguyen)");
        assertEquals(List.of(), store.lastChanges());
        assertEquals(0, backups(dir, "config.bak-").size());
    }

    @Test
    void khongTaoBackupLanHaiKhiKhongConSua(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, "{ \"duel\": { \"feePercent\": 150 } }", StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        store.load();
        assertEquals(1, backups(dir, "config.bak-").size());

        store.reload();
        assertEquals(1, backups(dir, "config.bak-").size(), "lan nap sau khong con gi de sua");
    }

    @Test
    void khongVaCooldownBangKhongVanLaKhong(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                { "request": { "cooldownSeconds": 0 }, "duel": { "feePercent": 0 } }
                """, StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertEquals(0, config.request.cooldownSeconds, "0 = khong cooldown, hop le");
        assertEquals(0, config.duel.feePercent, "0 = khong thu phi, hop le");
        assertEquals(List.of(), store.lastChanges());
        assertEquals(0, backups(dir, "config.bak-").size());

        List<String> changes = config.normalize();
        assertEquals(0, config.request.cooldownSeconds);
        assertEquals(0, config.duel.feePercent);
        assertEquals(List.of(), changes, "normalize khong duoc doi 0 cua hai truong nay");
    }

    @Test
    void zeroCuaTruongBatBuocThiVeMacDinh(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                {
                  "request": { "timeoutSeconds": 0 },
                  "duel": { "durationMinutes": 0, "minAmount": 0, "maxAmount": 0 }
                }
                """, StandardCharsets.UTF_8);

        ThachDauConfig config = new ThachDauConfigStore(dir).load();

        assertEquals(60, config.request.timeoutSeconds);
        assertEquals(60, config.duel.durationMinutes);
        assertEquals(100L, config.duel.minAmount);
        assertEquals(1_000_000L, config.duel.maxAmount);
    }

    @Test
    void tinNhanTrongDungMacDinhVaCoGhiLog(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
                { "messages": { "requestSent": "  ", "acceptButton": null } }
                """, StandardCharsets.UTF_8);

        ThachDauConfigStore store = new ThachDauConfigStore(dir);
        ThachDauConfig config = store.load();

        assertEquals(new ThachDauConfig.Messages().requestSent, config.messages.requestSent);
        assertEquals(new ThachDauConfig.Messages().acceptButton, config.messages.acceptButton);
        assertTrue(store.lastChanges().stream()
                .anyMatch(c -> c.contains("messages.requestSent")));
    }

    @Test
    void normalizeBaoDungTruongCuSangMoi(@TempDir Path dir) {
        ThachDauConfig config = new ThachDauConfig();
        config.duel.feePercent = -5;
        config.request.timeoutSeconds = 1;

        List<String> changes = config.normalize();

        assertTrue(changes.stream().anyMatch(c -> c.equals("duel.feePercent: -5 -> 0 (ngoai khoang 0..100)")));
        assertTrue(changes.stream().anyMatch(c -> c.equals("request.timeoutSeconds: 1 -> 5 (ngoai khoang 5..3600)")));
        assertEquals(0, config.duel.feePercent);
        assertEquals(5, config.request.timeoutSeconds);
    }

    private static List<Path> backups(Path dir, String prefix) throws Exception {
        try (var stream = Files.list(dir)) {
            return stream.filter(p -> p.getFileName().toString().startsWith(prefix))
                    .collect(Collectors.toList());
        }
    }
}
