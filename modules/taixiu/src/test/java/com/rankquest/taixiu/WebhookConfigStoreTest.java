package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookConfigStoreTest {

    @Test
    void taoWebhookMacDinhVaGioiHanQuyen(@TempDir Path dir) throws Exception {
        WebhookConfigStore store = new WebhookConfigStore(dir.resolve("rankquest/taixiu"));

        WebhookConfig config = store.load();

        assertTrue(Files.exists(store.file()));
        assertFalse(config.enabled);
        assertEquals("", config.url);
        assertEquals("", config.secret);
        assertEquals("discord", config.format);
        assertEquals(java.util.List.of("opened", "settled", "voided"), config.events);
        assertTrue(config.includePools);
        assertFalse(config.includeWinners);
        assertEquals(10, config.timeoutSeconds);
        try {
            assertEquals(PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(store.file()));
        } catch (UnsupportedOperationException ignored) {
            // The test filesystem does not support POSIX permissions.
        }
    }

    @Test
    void migrateDefaultEventsAddsSessionOpenedToExistingConfig(@TempDir Path dir)
            throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("webhook.json");
        Files.writeString(file, """
                {
                  "enabled": true,
                  "url": "https://hooks.example.test/webhook",
                  "events": ["settled", "voided"]
                }
                """, StandardCharsets.UTF_8);
        WebhookConfigStore store = new WebhookConfigStore(configDir);

        assertEquals(java.util.List.of("opened", "settled", "voided"),
                store.load().events);
        assertTrue(Files.readString(file).contains("\"opened\""));
    }

    @Test
    void validateUrlVaChiChoHttpNoiBoKhiMoCo() {
        WebhookConfig config = new WebhookConfig();
        config.enabled = true;
        config.url = "https://hooks.example.test/webhooks/path-secret";
        config.secret = "signing-secret";

        assertNull(config.validate());
        assertTrue(config.enabled);

        config.url = "http://hooks.example.test/webhooks/path-secret";
        String error = config.validate();
        assertNotNull(error);
        assertFalse(config.enabled);
        assertFalse(error.contains(config.url));
        assertFalse(error.contains(config.secret));

        config.enabled = true;
        config.allowPrivateNetwork = true;
        config.url = "http://127.0.0.1:8080/webhooks/path-secret";
        assertNull(config.validate());
        assertTrue(config.enabled);

        config.url = "https://user:pass@hooks.example.test/webhooks/path-secret";
        error = config.validate();
        assertNotNull(error);
        assertFalse(config.enabled);
        assertFalse(error.contains("user:pass"));
    }

    @Test
    void urlSecretNuocNgoaiLogVaThongDiepLoi(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("webhook.json");
        String url = "http://hooks.example.test/webhooks/url-token-123";
        String secret = "signing-secret-456";
        Files.writeString(file, """
                {
                  "enabled": true,
                  "url": "%s",
                  "secret": "%s",
                  "allowPrivateNetwork": false
                }
                """.formatted(url, secret), StandardCharsets.UTF_8);
        ArrayList<String> capturedLogs = new ArrayList<>();
        WebhookConfigStore store = new WebhookConfigStore(
                configDir, capturedLogs::add, capturedLogs::add);

        store.load();
        String log = String.join("\n", capturedLogs);

        assertTrue(log.contains("http://hooks.example.test/***"));
        assertFalse(log.contains(url));
        assertFalse(log.contains(secret));
        assertFalse(store.current().enabled);
        assertFalse(store.current().validationError.contains(url));
        assertFalse(store.current().validationError.contains(secret));
        assertEquals("https://discord.example:8443/***",
                WebhookRedactor.maskUrl("https://user:secret@discord.example:8443/webhook/token"));
        String sanitized = WebhookRedactor.sanitize("failed " + url + " " + secret, url, secret);
        assertFalse(sanitized.contains(url));
        assertFalse(sanitized.contains(secret));
    }

    @Test
    void fileLoiDuocBackupKhongLogNoiDung(@TempDir Path dir) throws Exception {
        Path configDir = dir.resolve("rankquest/taixiu");
        Files.createDirectories(configDir);
        Path file = configDir.resolve("webhook.json");
        String url = "https://hooks.example.test/webhook/token-from-bad-file";
        String secret = "secret-from-bad-file";
        Files.writeString(file, "{\"url\":\"" + url + "\",\"secret\":\"" + secret
                + "\", broken", StandardCharsets.UTF_8);
        ArrayList<String> capturedLogs = new ArrayList<>();
        WebhookConfigStore store = new WebhookConfigStore(
                configDir, capturedLogs::add, capturedLogs::add);

        store.load();
        String log = String.join("\n", capturedLogs);

        assertFalse(log.contains(url));
        assertFalse(log.contains(secret));
        assertFalse(store.current().enabled);
        try (var files = Files.list(configDir)) {
            assertTrue(files.anyMatch(path ->
                    path.getFileName().toString().startsWith("webhook.broken-")));
        }
        assertTrue(Files.exists(file));
    }

}
