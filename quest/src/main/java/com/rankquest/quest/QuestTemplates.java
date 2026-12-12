package com.rankquest.quest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * TOAN BO nhiem vu nam trong MOT file duy nhat: config/rankquest/quests/quests.json
 * (settings + danh sach mau). Sua file nay la sua duoc nhiem vu, khong can dung code.
 *
 * File cu "templates.json" (neu co) se duoc doc va chuyen sang quests.json mot lan.
 */
public final class QuestTemplates {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** Tang so nay moi khi doi bo mau/so luong -> file cu tu sinh lai. */
    private static final int TEMPLATES_VERSION = 2;

    /** maxActive: so quest cung luc; slots: so nguoi duoc nhan 1 quest/ngay; deadline; chong lap N ngay. */
    public record Settings(int maxActive, int slotsPerQuest, int deadlineHours, int rotationDays,
                           int cancelPerDay, Map<String, Integer> dailyPerType,
                           int resetHour, int resetMinute, String zone, int maxActiveMoveJump,
                           int rotationHours, int hideWhenTakenBy) {

        public static Settings defaults() {
            Map<String, Integer> perType = new LinkedHashMap<>();
            perType.put("KILL", 6);
            perType.put("MINE", 6);
            perType.put("FARMING", 4);
            perType.put("MOVE", 2);
            perType.put("JUMP", 2);
            // 20 mau/do kho x 3 do kho = 60 nhiem vu moi luot, 12 tieng doi 1 lan
            return new Settings(3, 5, 24, 0, 3, perType, 0, 0, "Asia/Ho_Chi_Minh", 1, 12, 1);
        }

        public int countFor(Difficulty diff, QuestType type) {
            Integer n = dailyPerType.get(type.name());
            return n == null ? 0 : n;
        }

        public int totalPerDifficulty() {
            int sum = 0;
            for (int v : dailyPerType.values()) {
                sum += v;
            }
            return sum;
        }
    }

    private static final Map<QuestType, List<String>> TARGETS = Map.of(
            QuestType.MINE, List.of(
                    "minecraft:stone", "minecraft:deepslate", "minecraft:cobblestone",
                    "minecraft:coal_ore", "minecraft:deepslate_coal_ore", "minecraft:iron_ore",
                    "minecraft:deepslate_iron_ore", "minecraft:copper_ore", "minecraft:gold_ore",
                    "minecraft:deepslate_gold_ore", "minecraft:redstone_ore", "minecraft:lapis_ore",
                    "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:emerald_ore",
                    "minecraft:nether_quartz_ore",
                    "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log",
                    "minecraft:sand", "minecraft:gravel", "minecraft:dirt"),
            QuestType.KILL, List.of(
                    "minecraft:zombie", "minecraft:skeleton", "minecraft:creeper", "minecraft:spider",
                    "minecraft:cave_spider", "minecraft:enderman", "minecraft:witch", "minecraft:slime",
                    "minecraft:magma_cube", "minecraft:blaze", "minecraft:piglin", "minecraft:zombified_piglin",
                    "minecraft:husk", "minecraft:drowned", "minecraft:phantom", "minecraft:pillager",
                    "minecraft:vindicator", "minecraft:wither_skeleton", "minecraft:guardian", "minecraft:hoglin"),
            QuestType.FARMING, List.of(
                    "minecraft:wheat", "minecraft:carrots", "minecraft:potatoes", "minecraft:beetroots",
                    "minecraft:melon", "minecraft:pumpkin", "minecraft:sugar_cane", "minecraft:nether_wart",
                    "minecraft:cocoa", "minecraft:sweet_berry_bush", "minecraft:brown_mushroom",
                    "minecraft:red_mushroom", "minecraft:bamboo", "minecraft:kelp_plant",
                    "minecraft:cactus", "minecraft:sea_pickle", "minecraft:short_grass",
                    "minecraft:fern", "minecraft:vine"),
            QuestType.MOVE, List.of("minecraft:distance"),
            QuestType.JUMP, List.of("minecraft:jump")
    );

    private static int amountFor(QuestType type, Difficulty diff, int index) {
        // So luong "lam duoc": de 16-64, trung binh 64-192, kho 192-512
        int base = switch (type) {
            case MINE -> 16;
            case KILL -> 8;
            case FARMING -> 12;
            case MOVE -> 250;
            case JUMP -> 30;
        };
        double scale = switch (diff) {
            case EASY -> 1.0;
            case NORMAL -> 4.0;
            case HARD -> 12.0;
        };
        int value = (int) Math.round(base * scale * (1 + index * 0.06));
        if (type == QuestType.MOVE) {
            return Math.max(100, (value / 50) * 50);
        }
        if (type == QuestType.JUMP) {
            return Math.max(10, (value / 10) * 10);
        }
        return Math.max(4, (value / 4) * 4);
    }

    private static int rewardFor(Difficulty diff, int index) {
        int base = switch (diff) {
            case EASY -> 10;
            case NORMAL -> 40;
            case HARD -> 160;
        };
        return base + index * (diff == Difficulty.HARD ? 8 : 2);
    }

    private final Path file;
    private final Path legacyFile;
    private Settings settings = Settings.defaults();
    private final Map<String, QuestTemplate> byId = new LinkedHashMap<>();

    private QuestTemplates(Path dir) {
        this.file = dir.resolve("quests.json");
        this.legacyFile = dir.resolve("templates.json");
    }

    public static QuestTemplates load(Path configDir) {
        QuestTemplates store = new QuestTemplates(configDir.resolve("quests"));
        store.read();
        return store;
    }

    public Path file() {
        return file;
    }

    public Settings settings() {
        return settings;
    }

    public List<QuestTemplate> enabled() {
        List<QuestTemplate> out = new ArrayList<>();
        for (QuestTemplate t : byId.values()) {
            if (t.enabled()) {
                out.add(t);
            }
        }
        return out;
    }

    public List<QuestTemplate> byCombo(QuestType type, Difficulty diff) {
        List<QuestTemplate> out = new ArrayList<>();
        for (QuestTemplate t : byId.values()) {
            if (t.enabled() && t.type() == type && t.difficulty() == diff) {
                out.add(t);
            }
        }
        return out;
    }

    public QuestTemplate get(String id) {
        return byId.get(id);
    }

    public int size() {
        return byId.size();
    }

    public synchronized void reload() {
        byId.clear();
        read();
    }

    // ---------------- IO ----------------

    private void read() {
        Path source = Files.exists(file) ? file : (Files.exists(legacyFile) ? legacyFile : null);
        if (source == null) {
            generateDefaults();
            save();
            LOGGER.info("[RankQuest] da sinh {} mau nhiem vu mac dinh: {}", byId.size(), file);
            return;
        }
        try {
            String json = Files.readString(source, StandardCharsets.UTF_8);
            FileModel model = GSON.fromJson(json, FileModel.class);
            if (model == null) {
                throw new JsonSyntaxException("file rong");
            }
            if (model.templatesVersion < TEMPLATES_VERSION) {
                LOGGER.info("[RankQuest] bo mau nhiem vu cu (v{}), sinh lai v{}",
                        model.templatesVersion, TEMPLATES_VERSION);
                generateDefaults();
                save();
                return;
            }
            if (model.settings != null) {
                Map<String, Integer> perType = new LinkedHashMap<>(Settings.defaults().dailyPerType());
                if (model.settings.dailyPerType != null) {
                    for (var e : model.settings.dailyPerType.entrySet()) {
                        QuestType type = QuestType.byCode(e.getKey());
                        if (type != null) {
                            perType.put(type.name(), Math.max(0, e.getValue() == null ? 0 : e.getValue()));
                        }
                    }
                }
                int resetHour = model.settings.resetHour;
                int resetMinute = model.settings.resetMinute;
                String zone = (model.settings.zone == null || model.settings.zone.isBlank())
                        ? "Asia/Ho_Chi_Minh" : model.settings.zone.trim();
                int maxMoveJump = model.settings.maxActiveMoveJump <= 0
                        ? 1 : model.settings.maxActiveMoveJump;
                int rotationHours = model.settings.rotationHours <= 0 ? 12 : model.settings.rotationHours;
                int hideWhenTakenBy = model.settings.hideWhenTakenBy <= 0
                        ? 1 : model.settings.hideWhenTakenBy;
                settings = new Settings(
                        Math.max(1, model.settings.maxActive),
                        Math.max(1, model.settings.slotsPerQuest),
                        Math.max(1, model.settings.deadlineHours),
                        Math.max(0, model.settings.rotationDays),
                        Math.max(0, model.settings.cancelPerDay),
                        perType,
                        Math.max(0, Math.min(23, resetHour)),
                        Math.max(0, Math.min(59, resetMinute)),
                        zone,
                        maxMoveJump,
                        Math.max(1, Math.min(24, rotationHours)),
                        Math.max(1, hideWhenTakenBy));
            }
            if (model.templates != null) {
                for (TemplateModel t : model.templates) {
                    QuestTemplate parsed = toTemplate(t);
                    if (parsed != null) {
                        byId.put(parsed.id(), parsed);
                    }
                }
            }
            LOGGER.info("[RankQuest] nap {} mau nhiem vu tu {}", byId.size(), source.getFileName());
            if (source == legacyFile) {
                save();
                LOGGER.info("[RankQuest] da chuyen templates.json -> quests.json (1 file duy nhat)");
            }
        } catch (IOException | JsonSyntaxException e) {
            LOGGER.error("[RankQuest] {} loi ({}), dung bo mac dinh", source.getFileName(), e.toString());
            byId.clear();
            generateDefaults();
        }
    }

    private QuestTemplate toTemplate(TemplateModel t) {
        if (t == null || t.id == null || t.id.isBlank()) {
            return null;
        }
        QuestType type = QuestType.byCode(t.type);
        Difficulty diff = Difficulty.byName(t.difficulty);
        if (type == null || diff == null || t.target == null || t.amount <= 0) {
            LOGGER.warn("[RankQuest] bo qua mau nhiem vu loi: {}", t.id);
            return null;
        }
        String target = t.target.contains(":") ? t.target : "minecraft:" + t.target;
        return new QuestTemplate(t.id, type, diff, target, t.amount, Math.max(1, t.reward), t.enabled);
    }

    private void generateDefaults() {
        byId.clear();
        for (QuestType type : QuestType.values()) {
            List<String> pool = TARGETS.getOrDefault(type, List.of("minecraft:" + type.name().toLowerCase(Locale.ROOT)));
            for (Difficulty diff : Difficulty.values()) {
                for (int i = 0; i < 20; i++) {
                    String target = pool.get(i % pool.size());
                    String id = (type.name() + "_" + diff.name() + "_" + String.format(Locale.ROOT, "%02d", i + 1))
                            .toLowerCase(Locale.ROOT);
                    byId.put(id, new QuestTemplate(id, type, diff, target,
                            amountFor(type, diff, i), rewardFor(diff, i), true));
                }
            }
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            FileModel model = new FileModel();
            model.templatesVersion = TEMPLATES_VERSION;
            model.settings = new SettingsModel();
            model.settings.maxActive = settings.maxActive();
            model.settings.slotsPerQuest = settings.slotsPerQuest();
            model.settings.deadlineHours = settings.deadlineHours();
            model.settings.rotationDays = settings.rotationDays();
            model.settings.cancelPerDay = settings.cancelPerDay();
            model.settings.dailyPerType = new LinkedHashMap<>(settings.dailyPerType());
            model.settings.resetHour = settings.resetHour();
            model.settings.resetMinute = settings.resetMinute();
            model.settings.zone = settings.zone();
            model.settings.maxActiveMoveJump = settings.maxActiveMoveJump();
            model.settings.rotationHours = settings.rotationHours();
            model.settings.hideWhenTakenBy = settings.hideWhenTakenBy();
            model.templates = new ArrayList<>();
            for (QuestTemplate t : byId.values()) {
                TemplateModel tm = new TemplateModel();
                tm.id = t.id();
                tm.type = t.type().name();
                tm.difficulty = t.difficulty().name();
                tm.target = t.target();
                tm.amount = t.amount();
                tm.reward = t.reward();
                tm.enabled = t.enabled();
                model.templates.add(tm);
            }
            Files.writeString(file, GSON.toJson(model), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.error("[RankQuest] khong ghi duoc quests.json: {}", e.toString());
        }
    }

    // ---------------- JSON model ----------------

    private static final class FileModel {
        int templatesVersion;
        SettingsModel settings;
        List<TemplateModel> templates;
    }

    private static final class SettingsModel {
        int maxActive = 3;
        int slotsPerQuest = 5;
        int deadlineHours = 24;
        int rotationDays = 7;
        int cancelPerDay = 3;
        int resetHour = 0;
        int resetMinute = 0;
        String zone = "Asia/Ho_Chi_Minh";
        int maxActiveMoveJump = 1;
        /** So gio moi lan lam moi danh sach nhiem vu (12 = 2 lan/ngay). */
        int rotationHours = 12;
        /** An nhiem vu khoi danh sach khi da co bao nhieu nguoi nhan (1 = co nguoi lam la an). */
        int hideWhenTakenBy = 1;
        Map<String, Integer> dailyPerType;
    }

    private static final class TemplateModel {
        String id;
        String type;
        String difficulty;
        String target;
        int amount;
        int reward;
        boolean enabled = true;
    }
}
