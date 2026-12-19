package com.rankquest.gachapet;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * config/rankquest/gachapet.json - giá rương, trọng số quay, thuế Thẻ Point.
 * <p>File hỏng -> giữ giá trị mặc định, không crash, không ghi đè file admin.</p>
 */
public final class GpConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/gachapet.json";

    public int version = 1;

    // ===== Giá rương (Point) =====
    public long chest1Price = 500;
    public long chest2Price = 1500;
    public long chest3Price = 5000;

    // ===== Trọng số quay từng rương [Key, ThẻPoint, Quặng, Rỗng] =====
    public int chest1KeyPet = 20;
    public int chest1PointCard = 30;
    public int chest1Ore = 35;
    public int chest1Empty = 15;

    public int chest2KeyPet = 30;
    public int chest2PointCard = 30;
    public int chest2Ore = 30;
    public int chest2Empty = 10;

    public int chest3KeyPet = 45;
    public int chest3PointCard = 25;
    public int chest3Ore = 25;
    public int chest3Empty = 5;

    // ===== Trọng số bậc Key (trong rương đã trúng Key) =====
    public int keyCommonWeight = 60;
    public int keyUncommonWeight = 30;
    public int keyRareWeight = 10;

    // ===== Thẻ Point =====
    public long chest1PointCardBase = 300;
    public long chest2PointCardBase = 1000;
    public long chest3PointCardBase = 3000;
    /** Thuế TNCN khi nhận Point từ thẻ (%, VD 10 = 10%). */
    public double pointCardTaxPercent = 10.0;

    // ===== Quặng =====
    public List<String> oreItems = new ArrayList<>(List.of(
            "minecraft:coal", "minecraft:iron_ingot", "minecraft:gold_ingot",
            "minecraft:diamond", "minecraft:emerald"));
    public int oreMinCount = 8;
    public int oreMaxCount = 32;

    // ===== Item linh tinh khi quay hụt =====
    public List<String> fillerItems = new ArrayList<>(List.of(
            "minecraft:stick", "minecraft:string", "minecraft:bone", "minecraft:leather"));

    /** Số pet tối đa mỗi bậc (20/20/20 theo spec). */
    public int maxPerRarity = 20;

    public void normalize() {
        chest1Price = clampMin1(chest1Price);
        chest2Price = clampMin1(chest2Price);
        chest3Price = clampMin1(chest3Price);
        chest1KeyPet = clamp0(chest1KeyPet);
        chest1PointCard = clamp0(chest1PointCard);
        chest1Ore = clamp0(chest1Ore);
        chest1Empty = clamp0(chest1Empty);
        chest2KeyPet = clamp0(chest2KeyPet);
        chest2PointCard = clamp0(chest2PointCard);
        chest2Ore = clamp0(chest2Ore);
        chest2Empty = clamp0(chest2Empty);
        chest3KeyPet = clamp0(chest3KeyPet);
        chest3PointCard = clamp0(chest3PointCard);
        chest3Ore = clamp0(chest3Ore);
        chest3Empty = clamp0(chest3Empty);
        keyCommonWeight = clamp0(keyCommonWeight);
        keyUncommonWeight = clamp0(keyUncommonWeight);
        keyRareWeight = clamp0(keyRareWeight);
        chest1PointCardBase = clampMin1(chest1PointCardBase);
        chest2PointCardBase = clampMin1(chest2PointCardBase);
        chest3PointCardBase = clampMin1(chest3PointCardBase);
        pointCardTaxPercent = Math.max(0.0, Math.min(100.0, pointCardTaxPercent));
        oreMinCount = Math.max(1, oreMinCount);
        oreMaxCount = Math.max(oreMinCount, oreMaxCount);
        maxPerRarity = Math.max(1, Math.min(200, maxPerRarity));
        if (oreItems == null) oreItems = new ArrayList<>();
        if (fillerItems == null) fillerItems = new ArrayList<>();
    }

    private static long clampMin1(long value) {
        return Math.max(1, value);
    }

    private static int clamp0(int value) {
        return Math.max(0, value);
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest");
    }

    public static GpConfig load() {
        GpConfig cfg = new GpConfig();
        try {
            Path file = dir().resolve("gachapet.json");
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = GpConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[GachaPet] tao gachapet.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                GpConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), GpConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[GachaPet] loi doc gachapet.json: {} - dung mac dinh", e.toString());
        }
        cfg.normalize();
        return cfg;
    }

    public static GpConfig reload() {
        return load();
    }
}
