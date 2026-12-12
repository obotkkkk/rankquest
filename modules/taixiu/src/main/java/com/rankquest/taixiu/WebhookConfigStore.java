package com.rankquest.taixiu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class WebhookConfigStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();
    private static final String OWNER_ONLY = "rw-------";
    private static final List<String> PREVIOUS_DEFAULT_EVENTS = List.of("settled", "voided");

    private final Path configFile;
    private final Consumer<String> warningLogger;
    private final Consumer<String> errorLogger;
    private volatile WebhookConfig current = new WebhookConfig();

    public WebhookConfigStore(Path configDir) {
        this(configDir,
                message -> LOGGER.warn("[RankQuest] {}", message),
                message -> LOGGER.error("[RankQuest] {}", message));
    }

    WebhookConfigStore(Path configDir, Consumer<String> warningLogger,
                       Consumer<String> errorLogger) {
        this.configFile = configDir.resolve("webhook.json");
        this.warningLogger = Objects.requireNonNull(warningLogger);
        this.errorLogger = Objects.requireNonNull(errorLogger);
    }

    public synchronized WebhookConfig load() {
        try {
            Files.createDirectories(configFile.getParent());
            if (Files.notExists(configFile)) {
                current = new WebhookConfig();
                current.validate();
                writeDefault();
                return current;
            }

            restrictPermissions();
            WebhookConfig parsed = GSON.fromJson(
                    Files.readString(configFile, StandardCharsets.UTF_8), WebhookConfig.class);
            if (parsed == null) {
                throw new IllegalArgumentException("Webhook config rong");
            }
            boolean migrated = migrateDefaultEvents(parsed);
            String validationError = parsed.validate();
            current = parsed;
            if (migrated) {
                writeCurrent();
            }
            if (validationError != null) {
                warningLogger.accept(validationError);
            }
            return current;
        } catch (IOException | JsonParseException | IllegalArgumentException e) {
            errorLogger.accept("webhook.json loi; webhook da tat va file se duoc backup");
            backupBroken();
            current = new WebhookConfig();
            current.validate();
            writeDefault();
            return current;
        }
    }

    public synchronized WebhookConfig reload() {
        return load();
    }

    public WebhookConfig current() {
        return current.copy();
    }

    public Path file() {
        return configFile;
    }

    private void writeDefault() {
        try {
            try {
                Files.createFile(configFile,
                        PosixFilePermissions.asFileAttribute(
                                PosixFilePermissions.fromString(OWNER_ONLY)));
            } catch (UnsupportedOperationException e) {
                Files.createFile(configFile);
            }
            Files.writeString(configFile, GSON.toJson(current), StandardCharsets.UTF_8);
            restrictPermissions();
        } catch (IOException e) {
            errorLogger.accept("khong ghi duoc webhook.json mac dinh");
        }
    }

    private boolean migrateDefaultEvents(WebhookConfig config) {
        if (PREVIOUS_DEFAULT_EVENTS.equals(config.events)) {
            config.events = new ArrayList<>(new WebhookConfig().events);
            return true;
        }
        return false;
    }

    private void writeCurrent() {
        try {
            Files.writeString(configFile, GSON.toJson(current), StandardCharsets.UTF_8);
            restrictPermissions();
        } catch (IOException e) {
            errorLogger.accept("khong cap nhat duoc webhook.json sau khi nang cap");
        }
    }

    private void restrictPermissions() {
        try {
            Files.setPosixFilePermissions(configFile,
                    PosixFilePermissions.fromString(OWNER_ONLY));
        } catch (UnsupportedOperationException ignored) {
            // POSIX permissions are not available on every filesystem.
        } catch (IOException e) {
            warningLogger.accept("khong the gioi han quyen truy cap webhook.json");
        }
    }

    private void backupBroken() {
        if (Files.notExists(configFile)) {
            return;
        }
        Path backup = configFile.resolveSibling(
                "webhook.broken-" + System.currentTimeMillis() + ".json");
        try {
            Files.move(configFile, backup, StandardCopyOption.REPLACE_EXISTING);
            warningLogger.accept("webhook.json loi da duoc doi ten: " + backup.getFileName());
        } catch (IOException e) {
            errorLogger.accept("khong backup duoc webhook.json loi");
        }
    }
}
