package com.rankquest.top;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * config/rankquest/top/top.json - nguong toi thieu de duoc tinh vao top.
 *
 * Vi du: minPoint 1000 => ai duoi 1.000 Point khong len bang.
 */
public final class TopConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/top.json";
    /** Tang so nay khi doi bo rank mac dinh -> top.json cu duoc backup roi thay bang bo moi. */
    private static final int CONFIG_VERSION = 2;

    /** Phien ban file cau hinh. File cu khong co field nay -> 1 (de tu nang cap). */
    public int version = 1;

    /** Nguong toi thieu (>=) de duoc tinh vao bang. */
    public int minPoint = 1000;
    public int minKill = 5;
    public int minMine = 100;
    public int minBreed = 5;
    public int minFarm = 20;
    public int minFish = 5;
    /** So phut cap nhat bang 1 lan. */
    public int refreshMinutes = 60;
    /** Thuong Point moi ngay cho top 1/2/3. */
    public int[] dailyPoints = {5000, 3000, 2000};
    /** Cau hinh rank thuong theo tung bang: point / kill / mine, moi bang 3 bac (top 1..3). */
    public java.util.Map<String, java.util.List<RankEntry>> ranks;

    /** 1 bac rank top trong config. */
    public static class RankEntry {
        public String display;
        public String prefix;
        public int questSlots;
        public int cancelPerDay;
        public int rewardBonusPct;

        public RankEntry() {
        }

        public RankEntry(String display, String prefix, int questSlots, int cancelPerDay, int rewardBonusPct) {
            this.display = display;
            this.prefix = prefix;
            this.questSlots = questSlots;
            this.cancelPerDay = cancelPerDay;
            this.rewardBonusPct = rewardBonusPct;
        }
    }

    /** Bac rank theo config (co the null neu chua cau hinh). */
    public RankEntry rank(String category, int position) {
        if (ranks == null || position < 1) {
            return null;
        }
        var list = ranks.get(category);
        if (list == null || list.size() < position) {
            return null;
        }
        return list.get(position - 1);
    }

    private static TopConfig current;

    public static synchronized TopConfig get() {
        if (current == null) {
            current = load();
        }
        return current;
    }

    public static synchronized void reload() {
        current = load();
    }

    public int minFor(String category) {
        return switch (category) {
            case "point" -> Math.max(0, minPoint);
            case "kill" -> Math.max(1, minKill);
            case "mine" -> Math.max(1, minMine);
            case "breed" -> Math.max(1, minBreed);
            case "farm" -> Math.max(1, minFarm);
            case "fish" -> Math.max(1, minFish);
            default -> 1;
        };
    }

    public int pointsFor(int position) {
        int[] arr = dailyPoints == null ? new int[]{5000, 3000, 2000} : dailyPoints;
        return position >= 1 && position <= arr.length ? Math.max(0, arr[position - 1]) : 0;
    }

    private static TopConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest/top");
        } catch (Throwable t) {
            return new TopConfig(); // khong co game (vd. unit test) -> mac dinh
        }
        Path file = dir.resolve("top.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = TopConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[RankQuest] tao top.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                TopConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), TopConfig.class);
                if (parsed != null && parsed.version >= CONFIG_VERSION) {
                    return parsed;
                }
                if (parsed != null) {
                    // File cu (vd. version 1) -> backup lai roi thay bang bo rank moi trong jar
                    Path backup = dir.resolve("top-old-" + System.currentTimeMillis() + ".json");
                    try {
                        Files.move(file, backup);
                        LOGGER.info("[RankQuest] top.json cu (v{}) da backup -> {}", parsed.version, backup);
                    } catch (IOException e) {
                        LOGGER.warn("[RankQuest] khong backup duoc top.json cu: {}", e.toString());
                    }
                    try (InputStream in = TopConfig.class.getResourceAsStream(RESOURCE)) {
                        if (in != null) {
                            Files.write(file, in.readAllBytes());
                            TopConfig fresh = GSON.fromJson(
                                    Files.readString(file, StandardCharsets.UTF_8), TopConfig.class);
                            if (fresh != null) {
                                LOGGER.info("[RankQuest] da nang cap top.json len v{}", CONFIG_VERSION);
                                return fresh;
                            }
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[RankQuest] loi doc top.json: {}, dung mac dinh", e.toString());
        }
        return new TopConfig();
    }
}
