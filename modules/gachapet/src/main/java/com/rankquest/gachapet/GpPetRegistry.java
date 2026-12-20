package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.PetRarity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 60 pet mặc định: 20 COMMON + 20 UNCOMMON + 20 RARE, ngoại hình = mob vanilla.
 * Mỗi pet có stat buff + giảm thuế qua GpPetStatSchema.
 */
public final class GpPetRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /**
     * Định nghĩa 1 pet (dữ liệu thuần, dùng cho GUI/quay).
     *
     * @param iconId        item đại diện tuỳ chỉnh cho GUI/animation (null = theo mob)
     * @param fileEquipment trang bị khai báo trong file JSON của pet (null = theo config cấp)
     */
    public record PetDef(String typeId, String displayName, String mobEntityType,
                         GpPetRarity rarity, Map<String, String> attributes,
                         String iconId, Map<String, String> fileEquipment) {

        /** Tiện lợi cho pet mặc định (60 pet trong code). */
        public PetDef(String typeId, String displayName, String mobEntityType,
                      GpPetRarity rarity, Map<String, String> attributes) {
            this(typeId, displayName, mobEntityType, rarity, attributes, null, null);
        }

        /** ID đăng ký trong Core: prefix gp_ + typeId. */
        public String coreTypeId() {
            return "gp_" + typeId;
        }

        public PetRarity coreRarity() {
            return PetRarity.parse(rarity.name());
        }

        public String label() {
            return rarity.color() + displayName;
        }
    }

    private static final List<PetDef> PETS = new ArrayList<>();
    /** Số pet mặc định trong code (60) - pet tuỳ chỉnh nạp thêm từ file JSON. */
    private static int builtinCount = 0;

    // ===== v3: nhóm + allowGacha + pet tự sinh (side-map, không phá record PetDef) =====
    /** typeId -> nhóm (animal | monster | boss); null = suy theo rarity. */
    private static final Map<String, String> GROUPS = new LinkedHashMap<>();
    /** typeId -> cho phép xuất hiện trong gacha (mặc định true). */
    private static final Map<String, Boolean> GACHA_OK = new LinkedHashMap<>();
    /** typeId -> pet tự sinh từ registry (bị bỏ khi rebuild, không đè pet admin). */
    private static final java.util.Set<String> AUTO_IDS = new java.util.HashSet<>();

    /** Nhóm của pet: khai báo > tự sinh > suy theo rarity (COMMON=animal, UNCOMMON=monster,
     *  RARE=boss) - đúng spec "phân loại phải có thể cấu hình, không chỉ dựa vào tên". */
    public static String groupOf(PetDef def) {
        if (def == null) {
            return "animal";
        }
        String declared = GROUPS.get(def.typeId());
        if (declared != null) {
            return GpPetRoller.normalizeGroup(declared);
        }
        return switch (def.rarity()) {
            case UNCOMMON -> "monster";
            case RARE -> "boss";
            default -> "animal";
        };
    }

    /** Pet có được xuất hiện trong gacha không (mặc định true). */
    public static boolean gachaAllowed(PetDef def) {
        return def == null || GACHA_OK.getOrDefault(def.typeId(), Boolean.TRUE);
    }

    /** Đặt nhóm + allowGacha cho 1 pet (dùng bởi loader JSON và bộ tự sinh). */
    public static synchronized void setFlags(String typeId, String group, Boolean allowGacha) {
        if (typeId == null) {
            return;
        }
        if (group != null) {
            GROUPS.put(typeId, GpPetRoller.normalizeGroup(group));
        }
        if (allowGacha != null) {
            GACHA_OK.put(typeId, allowGacha);
        }
    }

    /** Danh sách pet của 1 bậc CHỈ gồm pet được phép gacha (pool quay). */
    public static List<PetDef> byRarityGacha(GpPetRarity rarity) {
        return byRarity(rarity).stream().filter(GpPetRegistry::gachaAllowed).toList();
    }

    /** Xoá các pet TỰ SINH (rebuild theo registry/config) - pet admin + mặc định giữ nguyên. */
    public static synchronized void clearAuto() {
        PETS.removeIf(def -> AUTO_IDS.contains(def.typeId()));
        AUTO_IDS.forEach(id -> {
            GROUPS.remove(id);
            GACHA_OK.remove(id);
        });
        AUTO_IDS.clear();
    }

    /** Đăng ký 1 pet tự sinh; trả về false nếu trùng id hoặc mob đã có pet khác dùng. */
    public static synchronized boolean registerAuto(PetDef def, String group, boolean allowGacha) {
        if (def == null || def.typeId() == null) {
            return false;
        }
        boolean exists = PETS.stream().anyMatch(p -> p.typeId().equals(def.typeId())
                || p.mobEntityType().equalsIgnoreCase(def.mobEntityType()));
        if (exists) {
            return false; // pet mặc định/admin JSON cho mob này đã có - KHÔNG ghi đè
        }
        if (!PETS.add(def)) {
            return false;
        }
        AUTO_IDS.add(def.typeId());
        setFlags(def.typeId(), group, allowGacha);
        return true;
    }

    /**
     * Chọn 1 pet còn thiếu từ pool theo TRỌNG SỐ nhóm (boss hiếm hơn monster, monster
     * hiếm hơn animal). Pet không cho phép gacha bị loại. owned = core typeIds "gp_xxx".
     */
    public static PetDef pickMissingPetWeighted(List<PetDef> poolOfRarity,
                                                java.util.Set<String> ownedCoreTypeIds,
                                                double animalWeight, double monsterWeight,
                                                double bossWeight) {
        List<PetDef> missing = poolOfRarity.stream()
                .filter(def -> gachaAllowed(def))
                .filter(def -> !ownedCoreTypeIds.contains(def.coreTypeId()))
                .toList();
        if (missing.isEmpty()) {
            return null;
        }
        double total = 0;
        double[] weights = new double[missing.size()];
        for (int i = 0; i < missing.size(); i++) {
            weights[i] = switch (groupOf(missing.get(i))) {
                case "monster" -> Math.max(0, monsterWeight);
                case "boss" -> Math.max(0, bossWeight);
                default -> Math.max(0, animalWeight);
            };
            total += weights[i];
        }
        if (total <= 0) {
            return missing.get(RANDOM.nextInt(missing.size()));
        }
        double roll = RANDOM.nextDouble() * total;
        for (int i = 0; i < missing.size(); i++) {
            roll -= weights[i];
            if (roll < 0) {
                return missing.get(i);
            }
        }
        return missing.get(missing.size() - 1);
    }

    static {
        // ---------- COMMON (20) ----------
        pet("wolf", "Sói", "minecraft:wolf", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        pet("cat", "Mèo", "minecraft:cat", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        pet("horse", "Ngựa", "minecraft:horse", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_MOVEMENT_SPEED, "5"));
        pet("rabbit", "Thỏ", "minecraft:rabbit", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        pet("fox", "Cáo", "minecraft:fox", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        pet("parrot", "Vẹt", "minecraft:parrot", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        pet("cow", "Bò", "minecraft:cow", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03", GpPetStatSchema.ATTR_HEALTH_REGEN, "0.5"));
        pet("pig", "Heo", "minecraft:pig", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        pet("sheep", "Cừu", "minecraft:sheep", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        pet("chicken", "Gà", "minecraft:chicken", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        pet("turtle", "Rùa", "minecraft:turtle", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "3"));
        pet("llama", "Lạc đà", "minecraft:llama", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        pet("bee", "Ong", "minecraft:bee", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03", GpPetStatSchema.ATTR_FISHING_LUCK, "10"));
        pet("squid", "Mực", "minecraft:squid", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03", GpPetStatSchema.ATTR_FISHING_LUCK, "10"));
        pet("villager", "Dân làng", "minecraft:villager", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "5"));
        pet("mooshroom", "Bò nấm", "minecraft:mooshroom", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_HEALTH_REGEN, "0.5"));
        pet("goat", "Dê", "minecraft:goat", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "5"));
        pet("frog", "Ếch", "minecraft:frog", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        pet("allay", "Allay", "minecraft:allay", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_XP_GAIN, "5"));
        pet("axolotl", "Cá mang,tù", "minecraft:axolotl", GpPetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04", GpPetStatSchema.ATTR_HEALTH_REGEN, "1"));

        // ---------- UNCOMMON (20) ----------
        pet("guardian", "Cá vệ sĩ", "minecraft:guardian", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07", GpPetStatSchema.ATTR_ATTACK_POWER, "10"));
        pet("dolphin", "Cá heo", "minecraft:dolphin", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_MOVEMENT_SPEED, "10"));
        pet("phantom", "Phantom", "minecraft:phantom", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07", GpPetStatSchema.ATTR_ATTACK_POWER, "12"));
        pet("strider", "Strider", "minecraft:strider", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_MOVEMENT_SPEED, "8"));
        pet("sniffer", "Sniffer", "minecraft:sniffer", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "10"));
        pet("camel", "Lạc đà hai bướu", "minecraft:camel", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07"));
        pet("wandering_trader", "Thương nhân", "minecraft:wandering_trader", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE, "0.05"));
        pet("trader_llama", "Lạc đà thương nhân", "minecraft:llama", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE, "0.05"));
        pet("iron_golem", "Golem sắt", "minecraft:iron_golem", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "10"));
        pet("snow_golem", "Golem tuyết", "minecraft:snow_golem", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_HEALTH_REGEN, "1"));
        pet("shulker", "Shulker", "minecraft:shulker", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08", GpPetStatSchema.ATTR_ATTACK_POWER, "15"));
        pet("spider", "Nhện", "minecraft:spider", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "8"));
        pet("endermite", "Endermite", "minecraft:endermite", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_MOVEMENT_SPEED, "12"));
        pet("glow_squid", "Mực sáng", "minecraft:glow_squid", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_FISHING_LUCK, "15"));
        pet("zoglin", "Zoglin", "minecraft:zoglin", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07", GpPetStatSchema.ATTR_ATTACK_POWER, "15"));
        pet("hoglin", "Hoglin", "minecraft:hoglin", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06"));
        pet("breeze", "Breeze", "minecraft:breeze", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.03",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "15"));
        pet("blaze", "Blaze", "minecraft:blaze", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08", GpPetStatSchema.ATTR_ATTACK_POWER, "15"));
        pet("husk", "Husk", "minecraft:husk", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "8"));
        pet("stray", "Stray", "minecraft:stray", GpPetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "8"));

        // ---------- RARE (20) ----------
        pet("ender_dragon", "Rồng Ender", "minecraft:ender_dragon", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.12",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25"));
        pet("ghast", "Ghast", "minecraft:ghast", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "15"));
        pet("wither", "Wither", "minecraft:wither", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.12",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25"));
        pet("warden", "Warden", "minecraft:warden", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.15",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "20"));
        pet("elder_guardian", "Vệ sĩ trưởng", "minecraft:elder_guardian", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10", GpPetStatSchema.ATTR_MINING_EFFICIENCY, "15"));
        pet("magma_cube", "Magma Cube", "minecraft:magma_cube", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "10"));
        pet("zombie_villager", "Dân làng zombie", "minecraft:zombie_villager", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07", GpPetStatSchema.ATTR_HEALTH_REGEN, "1.5"));
        pet("skeleton_horse", "Ngựa xương", "minecraft:skeleton_horse", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09", GpPetStatSchema.ATTR_MOVEMENT_SPEED, "15"));
        pet("creeper", "Creeper", "minecraft:creeper", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10", GpPetStatSchema.ATTR_ATTACK_POWER, "20"));
        pet("pufferfish", "Cá nóc", "minecraft:pufferfish", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08", GpPetStatSchema.ATTR_HEALTH_REGEN, "2"));
        pet("salmon", "Cá hồi", "minecraft:salmon", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06", GpPetStatSchema.ATTR_FISHING_LUCK, "25"));
        pet("tropical_fish", "Cá nhiệt đới", "minecraft:tropical_fish", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05", GpPetStatSchema.ATTR_FISHING_LUCK, "20"));
        pet("ravager", "Ravager", "minecraft:ravager", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10", GpPetStatSchema.ATTR_ATTACK_POWER, "20"));
        pet("evoker", "Evoker", "minecraft:evoker", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE, "0.08"));
        pet("vindicator", "Vindicator", "minecraft:vindicator", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09",
                        GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE, "0.08"));
        pet("piglin_brute", "Piglin Brute", "minecraft:piglin_brute", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09", GpPetStatSchema.ATTR_ATTACK_POWER, "18"));
        pet("wither_skeleton", "Wither Skeleton", "minecraft:wither_skeleton", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09", GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "12"));
        pet("ancient_wolf", "Sói thượng cổ", "minecraft:wolf", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.11", GpPetStatSchema.ATTR_ATTACK_POWER, "15"));
        pet("crystal_golem", "Golem pha lê", "minecraft:iron_golem", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.13",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "20"));
        pet("storm_dragon", "Rồng Bão", "minecraft:ender_dragon", GpPetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.12",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "15"));
    }

    private static void pet(String typeId, String displayName, String mobEntityType,
                            GpPetRarity rarity, Map<String, String> attributes) {
        PETS.add(new PetDef(typeId, displayName, mobEntityType, rarity,
                new LinkedHashMap<>(attributes)));
        builtinCount = PETS.size();
    }

    private GpPetRegistry() {
    }

    public static List<PetDef> all() {
        return List.copyOf(PETS);
    }

    public static List<PetDef> byRarity(GpPetRarity rarity) {
        return PETS.stream().filter(def -> def.rarity() == rarity).toList();
    }

    public static java.util.Optional<PetDef> byTypeId(String typeId) {
        return PETS.stream().filter(def -> def.typeId().equals(typeId)).findFirst();
    }

    public static int count() {
        return PETS.size();
    }

    /** Số pet mặc định trong code (không tính pet tuỳ chỉnh từ file JSON). */
    public static int builtinCount() {
        return builtinCount;
    }

    /** Xoá các pet tuỳ chỉnh (nạp lại từ file - 60 pet mặc định giữ nguyên). */
    public static synchronized void clearCustom() {
        if (PETS.size() > builtinCount) {
            PETS.subList(builtinCount, PETS.size()).clear();
        }
        // Side-map chỉ giữ flag của pet mặc định còn lại
        GROUPS.keySet().retainAll(PETS.stream().map(PetDef::typeId).toList());
        GACHA_OK.keySet().retainAll(PETS.stream().map(PetDef::typeId).toList());
        AUTO_IDS.clear();
    }

    /**
     * Đăng ký 1 pet tuỳ chỉnh từ file JSON.
     *
     * @return true nếu nạp thành công; false nếu id trùng (pet mặc định hoặc file khác)
     */
    public static synchronized boolean registerCustom(PetDef def) {
        if (def == null || def.typeId() == null) {
            return false;
        }
        boolean exists = PETS.stream().anyMatch(p -> p.typeId().equalsIgnoreCase(def.typeId()));
        if (exists) {
            return false;
        }
        PETS.add(def);
        return true;
    }

    /** Đăng ký 60 pet type vào PetService của Core (idempotent). */
    public static void registerToCore() {
        if (!RankQuestAPI.isServiceReady()) {
            LOGGER.warn("[GachaPet] PetService chưa sẵn sàng - bỏ qua đăng ký.");
            return;
        }
        var pets = RankQuestAPI.pets();
        int registered = 0;
        for (PetDef def : PETS) {
            try {
                pets.registerPetType(new com.rankquest.api.pet.PetType(
                        "gp_" + def.typeId(),
                        def.displayName(),
                        def.coreRarity(),
                        100,
                        List.of("follow_owner")));
                registered++;
            } catch (IllegalArgumentException already) {
                // Đã đăng ký (reload) - bỏ qua
            } catch (RuntimeException e) {
                LOGGER.warn("[GachaPet] lỗi đăng ký pet {}: {}", def.typeId(), e.toString());
            }
        }
        LOGGER.info("[GachaPet] đã đăng ký {}/{} pet type vào Core.", registered, PETS.size());
    }
}
