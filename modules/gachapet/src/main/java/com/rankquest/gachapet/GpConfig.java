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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * config/rankquest/gachapet.json - giá rương, trọng số quay, thuế Thẻ Point,
 * tỷ lệ Key, tỷ lệ nhận Pet mới, animation, trang bị Pet.
 *
 * <p>File hỏng -> giữ giá trị mặc định, không crash, không ghi đè file admin.</p>
 *
 * <p><b>Migration v1 → v2 (tương thích ngược):</b> các trường cũ (chestNKeyPet,
 * keyCommonWeight 60/30/10...) được GIỮ NGUYÊN trong file nhưng engine không còn dùng
 * chúng làm tỷ lệ Key; thay vào đó dùng keyXxxPercent (5/4/3% theo từng lần mở rương).
 * Khi nạp file v1, module tự backup rồi ghi lại file mới (version 2) - không mất giá trị
 * admin đã tuỳ chỉnh cho giá rương/thẻ point/quặng.</p>
 */
public final class GpConfig {
    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/gachapet.json";

    public int version = 2;

    // ===== Giá rương (Point) =====
    public long chest1Price = 500;
    public long chest2Price = 2500;
    public long chest3Price = 10000;

    // ===== Trọng số PHẦN CÒN LẠI (88%) từng rương [ThẻPoint, Quặng, Rỗng] - tỷ lệ tương đối =====
    // (các trường Key cũ chestNKeyPet giữ lại trong JSON cho tương thích nhưng không còn dùng)
    public int chest1KeyPet = 8;
    public int chest1PointCard = 10;
    public int chest1Ore = 60;
    public int chest1Empty = 22;

    public int chest2KeyPet = 14;
    public int chest2PointCard = 8;
    public int chest2Ore = 64;
    public int chest2Empty = 14;

    public int chest3KeyPet = 20;
    public int chest3PointCard = 6;
    public int chest3Ore = 66;
    public int chest3Empty = 8;

    // ===== (cũ) Trọng số bậc Key - không còn dùng, giữ để tương thích file cũ =====
    public int keyCommonWeight = 60;
    public int keyUncommonWeight = 30;
    public int keyRareWeight = 10;

    // ===== v2: Tỷ lệ nhận Key TRỰC TIẾP theo từng lần mở rương (% - thống nhất 3 rương) =====
    // Tổng Key = 12%; 88% còn lại chia cho Thẻ Point / Quặng / Rỗng theo trọng số phía trên.
    public double keyCommonPercent = 5.0;
    public double keyUncommonPercent = 4.0;
    public double keyRarePercent = 3.0;

    // ===== v2: Tỷ lệ nhận Pet MỚI khi mở Key Pet (% - riêng từng loại Key) =====
    // Trượt -> nhận item linh tinh hoặc rỗng (thông báo rõ).
    public double commonPetSuccessPercent = 25.0;
    public double uncommonPetSuccessPercent = 15.0;
    public double rarePetSuccessPercent = 10.0;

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
    /** Số lượng filler khi trúng item linh tinh (min..max). */
    public int fillerMinCount = 4;
    public int fillerMaxCount = 8;

    /** Số pet tối đa mỗi bậc (20/20/20 theo spec). */
    public int maxPerRarity = 20;

    // ===== v2: Animation (bật/tắt + giới hạn tài nguyên) =====
    public boolean chestAnimationEnabled = true;
    public boolean petRevealAnimationEnabled = true;
    public boolean animationParticlesEnabled = true;
    /** Số rương ảo trong animation (mặc định 8 theo spec). */
    public int animationChestCount = 8;
    /** Tổng thời gian animation rương (ticks) - trần để không kéo dài quá lâu. */
    public int animationMaxTicks = 140;
    /** Số particle tối đa mỗi lần phát trong animation. */
    public int animationMaxParticlesPerBurst = 30;

    // ===== v2: Buff Pet theo cấp =====
    /** Số buff potion tối đa/da min theo cấp (Thường 0, Trung Bình 1-2, Thượng Cổ 2-3). */
    public int uncommonBuffMin = 1;
    public int uncommonBuffMax = 2;
    public int rareBuffMin = 2;
    public int rareBuffMax = 3;
    /** Trần amplifier (mức mạnh) theo cấp - chặn pet cấp thấp buff quá mạnh. */
    public int uncommonMaxAmplifier = 1;
    public int rareMaxAmplifier = 2;
    /** Khoảng tick reapplied buff (20 = 1 giây). */
    public int buffReapplyTicks = 40;

    // ===== v2: Cưỡi pet =====
    /** Cho phép chuột phải lên pet để cưỡi (chỉ chủ). */
    public boolean petRideEnabled = true;
    /** Tốc độ cưỡi (blocks/tick; 0.6 ≈ 12 block/s). */
    public double petRideSpeed = 0.6;
    /** Lực nhảy khi cưỡi bấm space. */
    public double petRideJumpPower = 0.55;

    // ===== v2: Pet biết bay =====
    /** Danh sách mob biết bay - bay lượn theo chủ, cưỡi Space để bay lên (không đi bộ). */
    public List<String> flyingMobs = new ArrayList<>(List.of(
            "minecraft:bee", "minecraft:parrot", "minecraft:allay", "minecraft:ghast",
            "minecraft:bat", "minecraft:phantom", "minecraft:vex", "minecraft:blaze",
            "minecraft:breeze", "minecraft:ender_dragon", "minecraft:wither"));
    /** Độ cao bay so với chân chủ (block). */
    public double flyingHeight = 1.2;

    // ===== v2: Lấp lánh pet đang trang bị =====
    public boolean petSparkleEnabled = true;
    /** Số particle mỗi đợt lấp lánh theo cấp (0 = tắt ở cấp đó). */
    public int sparkleCommonCount = 2;
    public int sparkleUncommonCount = 5;
    public int sparkleRareCount = 9;
    /** Chu kỳ lấp lánh (ticks). */
    public int sparklePeriodTicks = 30;

    /** Chiều cao pet sau thu nhỏ (block) - 0.9 ≈ nửa người chơi 1.8. 0 = tắt thu nhỏ. */
    public double petScaleHeight = 0.9;

    // ===== v2: Trang bị pet (hiển thị trên mô hình) =====
    /** Bộ trang bị mặc định theo cấp: head/chest/legs/feet/mainhand/offhand. */
    public Map<String, Map<String, String>> equipmentByRarity = new LinkedHashMap<>();
    /** Ghi đè theo từng pet typeId (vd "ender_dragon": {...}). */
    public Map<String, Map<String, String>> petEquipment = new LinkedHashMap<>();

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
        keyCommonPercent = clampPercent(keyCommonPercent);
        keyUncommonPercent = clampPercent(keyUncommonPercent);
        keyRarePercent = clampPercent(keyRarePercent);
        // Tổng tỷ lệ Key không vượt 100%
        double keyTotal = keyCommonPercent + keyUncommonPercent + keyRarePercent;
        if (keyTotal > 100.0) {
            double scale = 100.0 / keyTotal;
            keyCommonPercent *= scale;
            keyUncommonPercent *= scale;
            keyRarePercent *= scale;
        }
        commonPetSuccessPercent = clampPercent(commonPetSuccessPercent);
        uncommonPetSuccessPercent = clampPercent(uncommonPetSuccessPercent);
        rarePetSuccessPercent = clampPercent(rarePetSuccessPercent);
        chest1PointCardBase = clampMin1(chest1PointCardBase);
        chest2PointCardBase = clampMin1(chest2PointCardBase);
        chest3PointCardBase = clampMin1(chest3PointCardBase);
        pointCardTaxPercent = Math.max(0.0, Math.min(100.0, pointCardTaxPercent));
        oreMinCount = Math.max(1, oreMinCount);
        oreMaxCount = Math.max(oreMinCount, oreMaxCount);
        fillerMinCount = Math.max(1, fillerMinCount);
        fillerMaxCount = Math.max(fillerMinCount, fillerMaxCount);
        maxPerRarity = Math.max(1, Math.min(200, maxPerRarity));
        if (oreItems == null) oreItems = new ArrayList<>();
        if (fillerItems == null) fillerItems = new ArrayList<>();
        animationChestCount = Math.max(1, Math.min(16, animationChestCount));
        animationMaxTicks = Math.max(40, Math.min(600, animationMaxTicks));
        animationMaxParticlesPerBurst = Math.max(1, Math.min(200, animationMaxParticlesPerBurst));
        uncommonBuffMin = Math.max(0, uncommonBuffMin);
        uncommonBuffMax = Math.max(uncommonBuffMin, uncommonBuffMax);
        rareBuffMin = Math.max(0, rareBuffMin);
        rareBuffMax = Math.max(rareBuffMin, rareBuffMax);
        uncommonMaxAmplifier = Math.max(0, uncommonMaxAmplifier);
        rareMaxAmplifier = Math.max(uncommonMaxAmplifier, rareMaxAmplifier);
        buffReapplyTicks = Math.max(20, buffReapplyTicks);
        sparkleCommonCount = Math.max(0, sparkleCommonCount);
        sparkleUncommonCount = Math.max(0, sparkleUncommonCount);
        sparkleRareCount = Math.max(0, sparkleRareCount);
        sparklePeriodTicks = Math.max(10, sparklePeriodTicks);
        petScaleHeight = (Double.isNaN(petScaleHeight) || Double.isInfinite(petScaleHeight)
                || petScaleHeight < 0) ? 0 : Math.min(3.0, petScaleHeight);
        petRideSpeed = (Double.isNaN(petRideSpeed) || Double.isInfinite(petRideSpeed))
                ? 0.6 : Math.max(0.1, Math.min(2.5, petRideSpeed));
        petRideJumpPower = (Double.isNaN(petRideJumpPower) || Double.isInfinite(petRideJumpPower))
                ? 0.55 : Math.max(0.2, Math.min(1.5, petRideJumpPower));
        if (flyingMobs == null) {
            flyingMobs = new ArrayList<>(List.of(
                    "minecraft:bee", "minecraft:parrot", "minecraft:allay", "minecraft:ghast",
                    "minecraft:bat", "minecraft:phantom", "minecraft:vex", "minecraft:blaze",
                    "minecraft:breeze", "minecraft:ender_dragon", "minecraft:wither"));
        }
        flyingHeight = (Double.isNaN(flyingHeight) || Double.isInfinite(flyingHeight)
                || flyingHeight < 0) ? 1.2 : Math.min(6.0, flyingHeight);
        if (equipmentByRarity == null) equipmentByRarity = new LinkedHashMap<>();
        if (petEquipment == null) petEquipment = new LinkedHashMap<>();
        if (equipmentByRarity.isEmpty()) {
            equipmentByRarity.putAll(defaultEquipment());
        }
    }

    /** Bộ trang bị mặc định theo cấp (mobs không hỗ trợ sẽ bỏ qua an toàn). */
    public static Map<String, Map<String, String>> defaultEquipment() {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        // Thường: không trang bị (đơn giản, phân biệt cấp độ rõ ràng)
        out.put("COMMON", Map.of());
        // Trung Bình: giáp da + kiếm gỗ
        out.put("UNCOMMON", new LinkedHashMap<>(Map.of(
                "head", "minecraft:leather_helmet",
                "chest", "minecraft:leather_chestplate",
                "mainhand", "minecraft:wooden_sword")));
        // Thượng Cổ: giáp sắt + kiếm sắt
        out.put("RARE", new LinkedHashMap<>(Map.of(
                "head", "minecraft:iron_helmet",
                "chest", "minecraft:iron_chestplate",
                "legs", "minecraft:iron_leggings",
                "boots", "minecraft:iron_boots",
                "mainhand", "minecraft:iron_sword")));
        return out;
    }

    /** Trang bị của 1 pet: ưu tiên file JSON của pet > ghi đè typeId > mặc định theo cấp. */
    public Map<String, String> equipmentFor(GpPetRegistry.PetDef def) {
        if (def == null) {
            return Map.of();
        }
        if (def.fileEquipment() != null && !def.fileEquipment().isEmpty()) {
            return def.fileEquipment();
        }
        Map<String, String> override = petEquipment.get(def.typeId());
        if (override != null) {
            return override;
        }
        return equipmentByRarity.getOrDefault(def.rarity().name(), Map.of());
    }

    private static double clampPercent(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
            return 0;
        }
        return Math.min(100.0, value);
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
                    boolean needsUpgrade = parsed.version < 2;
                    // Giữ trường admin đã tuỳ chỉnh: chỉ upgrade cấu trúc, không reset giá trị
                    if (parsed.oreItems == null) parsed.oreItems = new ArrayList<>(List.of(
                            "minecraft:coal", "minecraft:iron_ingot", "minecraft:gold_ingot",
                            "minecraft:diamond", "minecraft:emerald"));
                    if (parsed.fillerItems == null) parsed.fillerItems = new ArrayList<>(List.of(
                            "minecraft:stick", "minecraft:string", "minecraft:bone", "minecraft:leather"));
                    parsed.normalize();
                    if (needsUpgrade) {
                        backupAndUpgrade(file, parsed);
                    }
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[GachaPet] loi doc gachapet.json: {} - dung mac dinh", e.toString());
        }
        cfg.normalize();
        return cfg;
    }

    /** Backup file cũ rồi ghi lại bản v2 (không mất tuỳ chỉnh của admin). */
    private static void backupAndUpgrade(Path file, GpConfig parsed) {
        try {
            Path backup = file.resolveSibling("gachapet.json.bak-v1-" + System.currentTimeMillis());
            Files.copy(file, backup);
            LOGGER.info("[GachaPet] da backup gachapet.json v1: {}", backup);
            parsed.version = 2;
            Files.writeString(file, GSON.toJson(parsed), StandardCharsets.UTF_8);
            LOGGER.info("[GachaPet] da nang cap gachapet.json len v2 (ty le Key 5/4/3%, "
                    + "tỷ lệ nhận Pet mới riêng từng Key, animation, buff, trang bị).");
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] khong ghi duoc gachapet.json v2 (van chay voi gia tri hien tai): {}",
                    e.toString());
        }
    }

    public static GpConfig reload() {
        return load();
    }
}
