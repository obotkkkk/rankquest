package com.rankquest.thachdau;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;

/**
 * Doc/ghi config.json cua thach dau.
 * - File hong: backup config.broken-*.json roi dung mac dinh.
 * - normalize co sua gia tri: backup config.bak-*.json truoc khi ghi de.
 * - Khoa la do admin tu them duoc giu nguyen.
 * - Khong co thay doi: khong ghi lai file.
 */
public final class ThachDauConfigStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private final Path configFile;
    private volatile ThachDauConfig current = new ThachDauConfig();
    private volatile List<String> lastChanges = List.of();

    public ThachDauConfigStore(Path configDir) {
        this.configFile = configDir.resolve("config.json");
    }

    public synchronized ThachDauConfig load() {
        try {
            Files.createDirectories(configFile.getParent());
            if (Files.notExists(configFile)) {
                ThachDauConfig fresh = new ThachDauConfig();
                lastChanges = List.copyOf(fresh.normalize());
                current = fresh;
                save(null);
                return current;
            }
            String text = Files.readString(configFile, StandardCharsets.UTF_8);
            JsonElement parsedTree = JsonParser.parseString(text);
            if (!parsedTree.isJsonObject()) {
                throw new IllegalArgumentException("Cau hinh phai la JSON object");
            }
            JsonObject tree = parsedTree.getAsJsonObject();
            ThachDauConfig parsed = GSON.fromJson(tree, ThachDauConfig.class);
            if (parsed == null) {
                throw new IllegalArgumentException("Cau hinh rong");
            }
            List<String> changes = parsed.normalize();
            current = parsed;
            lastChanges = List.copyOf(changes);
            if (!changes.isEmpty()) {
                for (String change : changes) {
                    LOGGER.warn("[RankQuest] thachdau config sua: {}", change);
                }
                backupBeforeOverwrite(text);
                save(tree);
            }
            return current;
        } catch (IOException | JsonParseException | IllegalArgumentException e) {
            LOGGER.error("[RankQuest] thachdau config.json loi ({}), backup va dung cau hinh mac dinh",
                    e.toString());
            backupBroken();
            ThachDauConfig fallback = new ThachDauConfig();
            lastChanges = List.copyOf(fallback.normalize());
            current = fallback;
            save(null);
            return current;
        }
    }

    public synchronized ThachDauConfig reload() {
        return load();
    }

    public ThachDauConfig current() {
        return current;
    }

    public Path file() {
        return configFile;
    }

    /** Cac thay doi cua lan nap gan nhat (rong = file da hop le, khong ghi lai). */
    public List<String> lastChanges() {
        return lastChanges;
    }

    /** Ghi config hien tai ra file, giu nguyen khoa la co trong {@code baseTree}. */
    private void save(JsonObject baseTree) {
        JsonObject target = baseTree == null ? new JsonObject() : baseTree;
        JsonObject updated = GSON.toJsonTree(current).getAsJsonObject();
        mergeKnown(target, updated);
        try {
            Files.writeString(configFile, GSON.toJson(target), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong ghi duoc thachdau config.json");
        }
    }

    /** Cap nhat cac truong da biet, giu nguyen khoa la o moi cap. */
    private static void mergeKnown(JsonObject target, JsonObject updated) {
        for (Map.Entry<String, JsonElement> entry : updated.entrySet()) {
            JsonElement existing = target.get(entry.getKey());
            JsonElement value = entry.getValue();
            if (existing != null && existing.isJsonObject() && value.isJsonObject()) {
                mergeKnown(existing.getAsJsonObject(), value.getAsJsonObject());
            } else {
                target.add(entry.getKey(), value);
            }
        }
    }

    private void backupBeforeOverwrite(String originalText) {
        Path backup = uniqueBackup("config.bak-");
        try {
            Files.writeString(backup, originalText, StandardCharsets.UTF_8);
            LOGGER.warn("[RankQuest] thachdau config da sua: ban goc luu tai {}", backup.getFileName());
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong tao duoc ban sao config truoc khi sua");
        }
    }

    private void backupBroken() {
        if (Files.notExists(configFile)) {
            return;
        }
        Path backup = uniqueBackup("config.broken-");
        try {
            Files.move(configFile, backup, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.warn("[RankQuest] thachdau config loi da doi ten thanh: {}", backup.getFileName());
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong backup duoc thachdau config.json loi");
        }
    }

    private Path uniqueBackup(String prefix) {
        long stamp = System.currentTimeMillis();
        Path candidate = configFile.resolveSibling(prefix + stamp + ".json");
        int suffix = 1;
        while (Files.exists(candidate)) {
            candidate = configFile.resolveSibling(prefix + stamp + "-" + suffix + ".json");
            suffix++;
        }
        return candidate;
    }
}
