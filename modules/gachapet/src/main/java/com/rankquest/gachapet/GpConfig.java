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
    public int chest1Ore = 25;
    public int chest1Empty = 65;

    public int chest2KeyPet = 14;
    public int chest2PointCard = 8;
    public int chest2Ore = 35;
    public int chest2Empty = 57;

    public int chest3KeyPet = 20;
    public int chest3PointCard = 6;
    public int chest3Ore = 45;
    public int chest3Empty = 49;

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
    public double commonPetSuccessPercent = 40.0;
    public double uncommonPetSuccessPercent = 25.0;
    public double rarePetSuccessPercent = 15.0;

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

    /** Số pet tối đa mỗi bậc - <b>0 = KHÔNG GIỚI HẠN</b> (mặc định từ v3: bỏ trần 20).
     *  Vẫn giữ field cho ai muốn tự đặt trần. */
    public int maxPerRarity = 0;

    // ===== v3: Pet tự sinh từ registry sinh vật Minecraft =====
    /** Bật pet tự sinh từ mọi entity hợp lệ (động vật, dân làng, quái, boss). */
    public boolean autoPetsEnabled = true;
    /** Trần an toàn số pet tự sinh (chặn registry khổng lồ làm nặng GUI). */
    public int autoPetMaxCount = 400;
    /** Entity bị loại khỏi pet tự sinh (id đầy đủ minecraft:xxx). */
    public List<String> autoPetDenylist = new ArrayList<>(List.of(
            "minecraft:ender_dragon", "minecraft:wither"));
    /** Ép vào nhóm BOSS dù không thuộc danh sách mặc định. */
    public List<String> bossEntities = new ArrayList<>(List.of(
            "minecraft:warden", "minecraft:elder_guardian"));
    /** Ép vào nhóm MONSTER (quái vật). */
    public List<String> monsterEntities = new ArrayList<>();
    /** Ép vào nhóm ANIMAL (động vật/dân làng). */
    public List<String> animalEntities = new ArrayList<>();
    /** Pool buff tiện ích (random cho pet monster/boss). */
    public List<String> utilBuffPool = new ArrayList<>(List.of(
            "speed", "haste", "jump_boost", "night_vision",
            "water_breathing", "fire_resistance", "resistance", "regeneration"));
    /** Pool buff chiến đấu (cộng thêm vào pool của monster/boss). */
    public List<String> combatBuffPool = new ArrayList<>();

    /** Cân bằng chỉ số + buff của 1 nhóm pet (A=animal, B=monster, C=boss). */
    public static final class GroupBalance {
        public double maxHealthMin = 0, maxHealthMax = 0;
        public double attackDamageMin = 0, attackDamageMax = 0;
        public double armorMin = 0, armorMax = 0;
        public double moveSpeedPercentMin = 0, moveSpeedPercentMax = 0;
        public double attackSpeedPercentMin = 0, attackSpeedPercentMax = 0;
        public int buffCountMin = 0, buffCountMax = 0;
        /** Độ mạnh buff tối đa (amplifier; 0 = mức I). */
        public int maxAmplifier = 0;
        /** Trọng số được chọn trong gacha (cao = dễ gặp hơn). */
        public double gachaWeight = 10;

        public void normalize() {
            maxHealthMin = sane(maxHealthMin, 0, 40);
            maxHealthMax = Math.max(maxHealthMin, sane(maxHealthMax, 0, 40));
            attackDamageMin = sane(attackDamageMin, 0, 20);
            attackDamageMax = Math.max(attackDamageMin, sane(attackDamageMax, 0, 20));
            armorMin = sane(armorMin, 0, 30);
            armorMax = Math.max(armorMin, sane(armorMax, 0, 30));
            moveSpeedPercentMin = sane(moveSpeedPercentMin, 0, 100);
            moveSpeedPercentMax = Math.max(moveSpeedPercentMin, sane(moveSpeedPercentMax, 0, 100));
            attackSpeedPercentMin = sane(attackSpeedPercentMin, 0, 100);
            attackSpeedPercentMax = Math.max(attackSpeedPercentMin, sane(attackSpeedPercentMax, 0, 100));
            buffCountMin = Math.max(0, buffCountMin);
            buffCountMax = Math.max(buffCountMin, buffCountMax);
            maxAmplifier = Math.max(0, Math.min(4, maxAmplifier));
            gachaWeight = sane(gachaWeight, 0, 1000);
        }

        private static double sane(double v, double lo, double hi) {
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return lo;
            }
            return Math.max(lo, Math.min(hi, v));
        }
    }

    /** Nhóm A - động vật/dân làng: chỉ số thấp, 0 buff mặc định. */
    public GroupBalance groupAnimal = new GroupBalance();
    /** Nhóm B - quái vật: chỉ số trung bình, 1-2 buff. */
    public GroupBalance groupMonster = defaultMonster();
    /** Nhóm C - boss: chỉ số cao, 3-4 buff mạnh, trọng số gacha thấp. */
    public GroupBalance groupBoss = defaultBoss();

    private static GroupBalance defaultMonster() {
        // v3.1 (feedback): giam manh chieu so chien dau - pet khong nen thanh "buff PVP";
        // buff chi la Tien ich (haste/dao nhanh, night vision, water breathing...)
        GroupBalance g = new GroupBalance();
        g.maxHealthMin = 0; g.maxHealthMax = 2;
        g.attackDamageMin = 0; g.attackDamageMax = 2;
        g.armorMin = 0; g.armorMax = 2;
        g.moveSpeedPercentMin = 0; g.moveSpeedPercentMax = 5;
        g.attackSpeedPercentMin = 0; g.attackSpeedPercentMax = 5;
        g.buffCountMin = 1; g.buffCountMax = 2;
        g.maxAmplifier = 1;
        g.gachaWeight = 5;
        return g;
    }

    private static GroupBalance defaultBoss() {
        // v3.1 (feedback): boss van cao nhat nhung du't dat - khong bien thanh buff PVP;
        // buff thuần tiện ích (đào nhanh, nhìn đêm, lặn, chống lửa...)
        GroupBalance g = new GroupBalance();
        g.maxHealthMin = 2; g.maxHealthMax = 6;
        g.attackDamageMin = 1; g.attackDamageMax = 3;
        g.armorMin = 0; g.armorMax = 4;
        g.moveSpeedPercentMin = 0; g.moveSpeedPercentMax = 8;
        g.attackSpeedPercentMin = 0; g.attackSpeedPercentMax = 8;
        g.buffCountMin = 3; g.buffCountMax = 4;
        g.maxAmplifier = 1;
        g.gachaWeight = 1;
        return g;
    }

    /** Cân bằng của nhóm (animal | monster | boss); nhóm lạ -> animal. */
    public GroupBalance group(String group) {
        return switch (GpPetRoller.normalizeGroup(group)) {
            case "monster" -> groupMonster;
            case "boss" -> groupBoss;
            default -> groupAnimal;
        };
    }

    /** Buff ảnh hưởng PvP - CHẶN vĩnh viễn kể cả khi admin đưa vào config
     *  (yêu cầu: xoá buff tăng sức mạnh, hồi máu, bảo vệ, bay nhanh... khỏi PvP). */
    public static final List<String> PVP_BUFF_DENYLIST = List.of(
            "strength", "regeneration", "resistance", "fire_resistance",
            "speed", "absorption", "saturation");

    /** Pool buff của nhóm: animal = rỗng (trừ khi admin đặt buffCount > 0 thì dùng util),
     *  monster = util + combat, boss = util + combat (amplifier cao hơn theo nhóm).
     *  Luôn loại buff PvP (PVP_BUFF_DENYLIST) - pet không bao giờ roll được buff PvP. */
    public List<String> buffPoolFor(String group) {
        String g = GpPetRoller.normalizeGroup(group);
        List<String> safe = new ArrayList<>();
        for (String b : utilBuffPool) {
            if (b != null && !PVP_BUFF_DENYLIST.contains(b.toLowerCase(java.util.Locale.ROOT).trim())) {
                safe.add(b);
            }
        }
        if ("animal".equals(g)) {
            // Nhóm A mặc định 0 buff; nếu admin cấu hình buffCountMin > 0 thì dùng pool util.
            return safe;
        }
        if (combatBuffPool != null) {
            for (String b : combatBuffPool) {
                if (b != null && !PVP_BUFF_DENYLIST.contains(b.toLowerCase(java.util.Locale.ROOT).trim())
                        && !safe.contains(b)) {
                    safe.add(b);
                }
            }
        }
        return safe;
    }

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

    /** v3.1: pet chỉ DI CHUYỂN theo chủ khi cách xa >= khoảng cách này (block);
     *  dưới ngưỡng thì ĐỨNG YÊN - hết hiện tượng tự nhích/dịch chuyển qua sau lưng. */
    public double followDistance = 2.0;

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
        // v3: 0 = không giới hạn; nếu đặt > 0 thì chỉ dùng làm trần mềm (không còn trần cứng 200)
        maxPerRarity = Math.max(0, maxPerRarity);
        autoPetMaxCount = Math.max(0, Math.min(2000, autoPetMaxCount));
        if (autoPetDenylist == null) autoPetDenylist = new ArrayList<>();
        if (bossEntities == null) bossEntities = new ArrayList<>(List.of("minecraft:warden", "minecraft:elder_guardian"));
        if (monsterEntities == null) monsterEntities = new ArrayList<>();
        if (animalEntities == null) animalEntities = new ArrayList<>();
        if (utilBuffPool == null || utilBuffPool.isEmpty()) {
            utilBuffPool = new ArrayList<>(List.of("speed", "haste", "jump_boost", "night_vision",
                    "water_breathing", "fire_resistance", "resistance", "regeneration"));
        }
        if (combatBuffPool == null) combatBuffPool = new ArrayList<>();
        if (groupAnimal == null) groupAnimal = new GroupBalance();
        if (groupMonster == null) groupMonster = defaultMonster();
        if (groupBoss == null) groupBoss = defaultBoss();
        groupAnimal.normalize();
        groupMonster.normalize();
        groupBoss.normalize();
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
        followDistance = (Double.isNaN(followDistance) || Double.isInfinite(followDistance)
                || followDistance < 0.5) ? 2.0 : Math.min(16.0, followDistance);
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
