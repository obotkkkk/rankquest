package com.rankquest.rank;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Doc config/rankquest/tickets/tickets.json (tu dong copy ban mac dinh tu jar).
 *
 * File cu (version thap hon) se duoc backup thanh tickets-old-<time>.json roi thay ban moi.
 */
public final class TicketStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final String RESOURCE = "/rankquest/tickets.json";
    private static final int TICKETS_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final Path file;
    private final Map<String, TicketDef> byId = new LinkedHashMap<>();
    private final List<TicketDef> ordered = new ArrayList<>();

    public TicketStore(Path configDir) {
        Path dir = configDir.resolve("tickets");
        this.file = dir.resolve("tickets.json");
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong tao duoc thu muc tickets: {}", e.toString());
        }
        reload();
    }

    public void reload() {
        byId.clear();
        ordered.clear();
        if (Files.notExists(file)) {
            copyDefaults();
        } else if (fileVersion() < TICKETS_VERSION) {
            backup();
            copyDefaults();
        }
        load();
    }

    private int fileVersion() {
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            var root = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            return root.has("version") ? root.get("version").getAsInt() : 1;
        } catch (IOException | RuntimeException e) {
            return 1;
        }
    }

    private void backup() {
        try {
            Path old = file.resolveSibling("tickets-old-" + System.currentTimeMillis() + ".json");
            Files.copy(file, old);
            LOGGER.info("[RankQuest] bo ve cu da backup: {}", old.getFileName());
        } catch (IOException e) {
            LOGGER.warn("[RankQuest] khong backup duoc tickets.json: {}", e.toString());
        }
    }

    private void copyDefaults() {
        try (InputStream in = TicketStore.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                LOGGER.error("[RankQuest] thieu resource {}", RESOURCE);
                return;
            }
            Files.write(file, in.readAllBytes());
            LOGGER.info("[RankQuest] tao tickets.json mac dinh: {}", file);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong ghi duoc tickets.json: {}", e.toString());
        }
    }

    private void load() {
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Model model = GSON.fromJson(json, Model.class);
            if (model == null || model.tickets == null) {
                return;
            }
            for (Row r : model.tickets) {
                if (r == null || r.id == null || r.name == null) {
                    continue;
                }
                TicketDef def = new TicketDef(
                        r.id, r.name, r.alias, r.price,
                        r.color == null ? "f" : r.color,
                        r.symbol == null ? "✦" : r.symbol,
                        Math.max(0, r.questSlots), Math.max(0, r.cancelPerDay),
                        Math.max(0, r.rewardBonusPct),
                        r.maxNameLen <= 0 ? 16 : r.maxNameLen,
                        r.enabled, r.order);
                byId.put(def.id(), def);
                ordered.add(def);
            }
            ordered.sort((a, b) -> Integer.compare(a.order(), b.order()));
            LOGGER.info("[RankQuest] nap {} ve tao rank tu config", ordered.size());
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[RankQuest] loi doc tickets.json: {}", e.toString());
        }
    }

    public List<TicketDef> all() {
        return List.copyOf(ordered);
    }

    public List<TicketDef> enabled() {
        return ordered.stream().filter(TicketDef::enabled).toList();
    }

    public TicketDef byId(String id) {
        return id == null ? null : byId.get(id);
    }

    public int size() {
        return ordered.size();
    }

    public Path file() {
        return file;
    }

    private static final class Model {
        int version;
        List<Row> tickets;
    }

    private static final class Row {
        String id;
        String name;
        String alias;
        int price;
        String color;
        String symbol;
        int questSlots;
        int cancelPerDay;
        int rewardBonusPct;
        int maxNameLen;
        boolean enabled = true;
        int order;
    }
}
