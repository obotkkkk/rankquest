package com.rankquest.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.rankquest.util.NameKey;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Doc/ghi config/rankquest/config.json.
 * P0: chi co bot.ds_bot + admin.ten_admin. Cac phase sau mo rong them node,
 * nhung van phai di qua mot cho reload/validate duy nhat (SPEC.md muc 3).
 */
public final class ConfigManager {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path configDir;
    private final Path configFile;

    private Config config = new Config();
    private final Set<String> adminKeys = new LinkedHashSet<>();
    private final Set<String> botKeys = new LinkedHashSet<>();
    private volatile Set<String> adminSnapshot = Set.of();
    private volatile Set<String> botSnapshot = Set.of();

    public ConfigManager(Path configDir) {
        this.configDir = configDir;
        this.configFile = configDir.resolve("config.json");
    }

    /** Load (hoac tao) config. Khong nem exception ra ngoai: loi -> dung default + log. */
    public synchronized void load() {
        try {
            Files.createDirectories(configDir);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong tao duoc thu muc config: {}", configDir, e);
        }

        if (Files.notExists(configFile)) {
            config = new Config();
            save();
            LOGGER.info("[RankQuest] da tao config mac dinh: {}", configFile);
        } else {
            try {
                String json = Files.readString(configFile, StandardCharsets.UTF_8);
                Config parsed = GSON.fromJson(json, Config.class);
                config = parsed == null ? new Config() : parsed;
            } catch (IOException | JsonSyntaxException e) {
                LOGGER.error("[RankQuest] config.json loi, dung gia tri mac dinh: {}", e.toString());
                backupBroken();
                config = new Config();
            }
        }

        validate();
        rebuildKeys();
    }

    public synchronized void reload() {
        load();
    }

    public synchronized void save() {
        try {
            Files.createDirectories(configDir);
            String json = GSON.toJson(config);
            Files.writeString(configFile, json, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong ghi duoc config: {}", e.toString());
        }
    }

    private void validate() {
        if (config == null) {
            config = new Config();
            return;
        }
        if (config.bot == null) {
            config.bot = new BotSection();
        }
        if (config.admin == null) {
            config.admin = new AdminSection();
        }
        if (config.economy == null) {
            config.economy = new EconomySection();
        }
        config.bot.ds_bot = cleanList(config.bot.ds_bot);
        config.admin.ten_admin = cleanList(config.admin.ten_admin);
    }

    private static List<String> cleanList(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in == null) {
            return out;
        }
        for (String s : in) {
            if (s == null) {
                continue;
            }
            String k = NameKey.of(s);
            if (!k.isEmpty() && !out.contains(k)) {
                out.add(k);
            }
        }
        return out;
    }

    private void rebuildKeys() {
        adminKeys.clear();
        adminKeys.addAll(config.admin.ten_admin);
        botKeys.clear();
        botKeys.addAll(config.bot.ds_bot);
        adminSnapshot = Set.copyOf(adminKeys);
        botSnapshot = Set.copyOf(botKeys);
    }

    private void backupBroken() {
        try {
            Path bad = configDir.resolve("config.broken-" + System.currentTimeMillis() + ".json");
            Files.move(configFile, bad);
            LOGGER.warn("[RankQuest] config loi da duoc doi ten: {}", bad.getFileName());
        } catch (IOException e) {
            LOGGER.warn("[RankQuest] khong backup duoc config loi: {}", e.toString());
        }
    }

    public boolean isAdminName(String playerName) {
        return adminSnapshot.contains(NameKey.of(playerName));
    }

    public boolean isBotName(String playerName) {
        return botSnapshot.contains(NameKey.of(playerName));
    }

    public synchronized int adminCount() {
        return adminKeys.size();
    }

    public synchronized int botCount() {
        return botKeys.size();
    }

    public synchronized Config raw() {
        return config;
    }

    public synchronized boolean strictIdempotency() {
        return config != null && config.economy != null && config.economy.strictIdempotency;
    }

    public Path file() {
        return configFile;
    }

    // ---- schema ----

    public static final class Config {
        public BotSection bot = new BotSection();
        public AdminSection admin = new AdminSection();
        public EconomySection economy = new EconomySection();
    }

    public static final class BotSection {
        public List<String> ds_bot = new ArrayList<>();
    }

    public static final class AdminSection {
        public List<String> ten_admin = new ArrayList<>();
    }

    public static final class EconomySection {
        public boolean strictIdempotency = false;
    }
}
