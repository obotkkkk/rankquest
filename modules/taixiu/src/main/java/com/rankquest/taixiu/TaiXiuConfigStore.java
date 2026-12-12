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

public final class TaiXiuConfigStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path configFile;
    private volatile TaiXiuConfig current = new TaiXiuConfig();

    public TaiXiuConfigStore(Path configDir) {
        this.configFile = configDir.resolve("config.json");
    }

    public synchronized TaiXiuConfig load() {
        try {
            Files.createDirectories(configFile.getParent());
            if (Files.notExists(configFile)) {
                current = new TaiXiuConfig();
                current.validate();
                saveDefault();
                return current;
            }

            TaiXiuConfig parsed = GSON.fromJson(
                    Files.readString(configFile, StandardCharsets.UTF_8), TaiXiuConfig.class);
            if (parsed == null) {
                throw new IllegalArgumentException("Cau hinh rong");
            }
            parsed.validate();
            current = parsed;
            return current;
        } catch (IOException | JsonParseException | IllegalArgumentException e) {
            LOGGER.error("[RankQuest] config.json loi, backup va dung cau hinh mac dinh");
            backupBroken();
            current = new TaiXiuConfig();
            current.validate();
            saveDefault();
            return current;
        }
    }

    public synchronized TaiXiuConfig reload() {
        return load();
    }

    public TaiXiuConfig current() {
        return current;
    }

    public Path file() {
        return configFile;
    }

    private void saveDefault() {
        try {
            Files.writeString(configFile, GSON.toJson(current), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong ghi duoc config.json mac dinh");
        }
    }

    private void backupBroken() {
        if (Files.notExists(configFile)) {
            return;
        }
        Path backup = configFile.resolveSibling(
                "config.broken-" + System.currentTimeMillis() + ".json");
        try {
            Files.move(configFile, backup, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.warn("[RankQuest] config.json loi da duoc doi ten: {}", backup.getFileName());
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong backup duoc config.json loi");
        }
    }
}
