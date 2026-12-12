package com.rankquest.rank;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
import com.rankquest.api.Perks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Kho rank: doc config/rankquest/ranks/ranks.json.
 * Lan dau chay se copy 160 rank mac dinh tu jar ra config de admin sua truc tiep.
 */
public final class RankStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/ranks.json";
    /** Tang so nay khi doi bo rank mac dinh -> file cu duoc backup va thay bang bo moi. */
    private static final int RANKS_VERSION = 4;

    private final Path file;
    private final Map<String, RankDef> byId = new LinkedHashMap<>();
    private List<RankDef> sorted = List.of();

    public RankStore(Path configDir) {
        this.file = configDir.resolve("ranks").resolve("ranks.json");
    }

    public Path file() {
        return file;
    }

    public List<RankDef> all() {
        return sorted;
    }

    public RankDef byId(String id) {
        return id == null ? null : byId.get(id.trim().toLowerCase(Locale.ROOT));
    }

    public int size() {
        return byId.size();
    }

    public synchronized void reload() {
        byId.clear();
        sorted = List.of();
        read();
    }

    private void read() {
        if (Files.notExists(file)) {
            copyDefaults();
        } else if (fileVersion() < RANKS_VERSION) {
            backup();
            copyDefaults();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            FileModel model = GSON.fromJson(json, FileModel.class);
            if (model == null || model.ranks == null) {
                throw new IOException("ranks.json rong");
            }
            for (RankModel r : model.ranks) {
                RankDef def = toDef(r);
                if (def != null) {
                    byId.put(def.id().toLowerCase(Locale.ROOT), def);
                }
            }
            List<RankDef> list = new ArrayList<>(byId.values());
            list.sort(Comparator.comparingInt(RankDef::order));
            sorted = List.copyOf(list);
            LOGGER.info("[RankQuest] nap {} rank tu config", sorted.size());
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong doc duoc ranks.json: {}. Thu copy lai tu jar.", e.toString());
            copyDefaults();
            if (byId.isEmpty()) {
                try {
                    String json = Files.readString(file, StandardCharsets.UTF_8);
                    FileModel model = GSON.fromJson(json, FileModel.class);
                    if (model != null && model.ranks != null) {
                        for (RankModel r : model.ranks) {
                            RankDef def = toDef(r);
                            if (def != null) {
                                byId.put(def.id().toLowerCase(Locale.ROOT), def);
                            }
                        }
                        List<RankDef> list = new ArrayList<>(byId.values());
                        list.sort(Comparator.comparingInt(RankDef::order));
                        sorted = List.copyOf(list);
                        LOGGER.info("[RankQuest] nap lai {} rank mac dinh", sorted.size());
                    }
                } catch (IOException ex) {
                    LOGGER.error("[RankQuest] van khong doc duoc ranks.json: {}", ex.toString());
                }
            }
        }
    }

    /** Doc "version" trong file; khong co -> 1. */
    private int fileVersion() {
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            FileModel model = GSON.fromJson(json, FileModel.class);
            return model == null || model.version <= 1 ? 1 : model.version;
        } catch (IOException | RuntimeException e) {
            return 1;
        }
    }

    /** Backup file cu truoc khi thay bo moi. */
    private void backup() {
        try {
            java.nio.file.Path old = file.resolveSibling("ranks-old-" + System.currentTimeMillis() + ".json");
            Files.copy(file, old);
            LOGGER.info("[RankQuest] bo rank cu da backup: {}", old.getFileName());
        } catch (IOException e) {
            LOGGER.warn("[RankQuest] khong backup duoc ranks.json: {}", e.toString());
        }
    }

    private void copyDefaults() {
        try {
            Files.createDirectories(file.getParent());
            try (InputStream in = RankStore.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    LOGGER.error("[RankQuest] khong tim thay {} trong jar", RESOURCE);
                    Files.writeString(file, "{\"ranks\":[]}", StandardCharsets.UTF_8);
                    return;
                }
                Files.write(file, in.readAllBytes());
                LOGGER.info("[RankQuest] da tao ranks.json mac dinh: {}", file);
            }
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong copy duoc ranks.json: {}", e.toString());
        }
    }

    private RankDef toDef(RankModel r) {
        if (r == null || r.id == null || r.id.isBlank() || r.name == null) {
            return null;
        }
        String prefix = r.prefix == null || r.prefix.isBlank() ? r.name : r.prefix;
        return new RankDef(
                r.id.trim(),
                r.name,
                r.displayName == null ? r.name : r.displayName,
                prefix,
                r.color == null ? "#FFFFFF" : r.color,
                r.color2 == null ? (r.color == null ? "#FFFFFF" : r.color) : r.color2,
                r.tier, r.level,
                r.roman == null ? "" : r.roman,
                Math.max(0, r.price),
                r.description == null ? "" : r.description,
                r.benefits == null ? List.of() : List.copyOf(r.benefits),
                r.cosmeticEntitlement,
                r.enabled,
                r.order,
                r.perks == null ? Perks.NONE
                        : new Perks(r.perks.questSlots, r.perks.cancelPerDay, r.perks.rewardBonusPct),
                r.abilities == null ? List.of() : List.copyOf(r.abilities)
        );
    }

    // ---------------- JSON model ----------------

    private static final class FileModel {
        int version;
        List<RankModel> ranks;
    }

    private static final class RankModel {
        String id;
        String name;
        String displayName;
        String prefix;
        String color;
        String color2;
        int tier;
        int level;
        String roman;
        int price;
        String description;
        List<String> benefits;
        List<String> abilities;
        @SerializedName("cosmeticEntitlement")
        boolean cosmeticEntitlement;
        boolean enabled = true;
        int order;
        PerkModel perks;
    }

    private static final class PerkModel {
        int questSlots;
        int cancelPerDay;
        int rewardBonusPct;
    }
}
