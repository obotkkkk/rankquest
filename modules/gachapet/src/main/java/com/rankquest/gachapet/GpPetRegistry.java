package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.PetService;
import net.minecraft.world.entity.EntityType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Đăng ký 60 pet type mặc định (20 COMMON + 20 UNCOMMON + 20 RARE).
 * Mỗi pet có:
 * - Vanilla mob entityType (render)
 * - Rarity bậc (CORE)
 * - Stat buff / giảm thuế qua GpPetStatSchema
 */
public final class GpPetRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Factory để tạo entityType từ String name – dùng lúc runtime khi spawn pet entity. */
    public static EntityType<?> entityTypeOf(String typeName) {
        return EntityType.byString(typeName).orElse(EntityType.CHICKEN);
    }

    // ===== Danh sách 60 loại pet mặc định =====

    /** Tổng số pet đã đăng ký. */
    public static int defaultCount() {
        return DEFAULT_PETS.size();
    }

    /** Bảng tên pet → PetConfigEntry. */
    private static final List<PetConfigEntry> DEFAULT_PETS = new ArrayList<>();

    static {
        // --- COMMON (20 con, rarity CORE = COMMON) ---
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.PetService;
import net.minecraft.world.entity.EntityType;

/**
 * Đăng ký 60 pet type mặc định (20 COMMON + 20 UNCOMMON + 20 RARE).
 * Mỗi pet có:
 * - Vanilla mob entityType (render)
 * - Rarity bậc (CORE = PetRarity.COMMON/UNCOMMON/RARE)
 * - Stat buff / giảm thuế qua GpPetStatSchema
 */
public final class GpPetRegistry {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    /** Factory để tạo entityType từ String name – dùng lúc runtime khi spawn pet entity. */
    public static EntityType<?> entityTypeOf(String typeName) {
        return EntityType.byString(typeName).orElse(EntityType.CHICKEN);
    }

    // ===== Danh sách 60 loại pet mặc định =====

    /** Tổng số pet đã đăng ký. */
    public static int defaultCount() {
        return DEFAULT_PETS.size();
    }

    /** Bảng tên pet → PetConfigEntry. */
    private static final List<PetConfigEntry> DEFAULT_PETS = new ArrayList<>();

    static {
        // --- COMMON (20 con) ---
        registerCommon("wolf", "Wolf", "minecraft:wolf", "§7Con chó sói", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerCommon("cat", "Cat", "minecraft:cat", "§7Mèo nhà", 0.04f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        registerCommon("horse", "Horse", "minecraft:horse", "§7Ngựa", 0.06f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06"));
        registerCommon("rabbit", "Rabbit", "minecraft:rabbit", "§7Thỏ", 0.03f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        registerCommon("fox", "Fox", "minecraft:fox", "§7Cáo", 0.04f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        registerCommon("parrot", "Parrot", "minecraft:parrot", "§7Vẹt", 0.03f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        registerCommon("ocelot", "Ocelot", "minecraft:ocelot", "§7Mèo rừng", 0.04f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        registerCommon("turtle", "Turtle", "minecraft:turtle", "§7Rùa", 0.03f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        registerCommon("llama", "Llama", "minecraft:llama", "§7Lạc đà", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerCommon("mooshroom", "Mooshroom", "minecraft:mooshroom", "§7Bò nấm", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerCommon("pillager", "Pillager", "minecraft:pillager", "§7Kẻ cướp", 0.06f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "10"
                ));
        registerCommon("villager", "Villager", "minecraft:villager", "§7Dân làng", 0.04f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "5"
                ));
        registerCommon("iron_golem", "Iron Golem", "minecraft:iron_golem", "§7Golem sắt", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "10"
                ));
        registerCommon("snow_golem", "Snow Golem", "gp:snow_golem", "§7Golem tuyết", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "0.5"
                ));
        registerCommon("bee", "Bee", "minecraft:bee", "§7Ong", 0.03f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03",
                        GpPetStatSchema.ATTR_FISHING_LUCK, "15"
                ));
        registerCommon("pig", "Pig", "minecraft:pig", "§7Heo", 0.02f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        registerCommon("cow", "Cow", "minecraft:cow", "§7Bò", 0.03f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.03"));
        registerCommon("sheep", "Sheep", "minecraft:sheep", "§7Cừu", 0.02f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        registerCommon("chicken", "Chicken", "minecraft:chicken", "§7Gà", 0.02f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.02"));
        registerCommon("allay", "Allay", "minecraft:allay", "§7Allay", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_XP_GAIN, "10"
                ));

        // --- UNCOMMON (20 con) ---
        registerUncommon("guardian", "Guardian", "minecraft:guardian", "§7Cá vệ sĩ", 0.07f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07"));
        registerUncommon("squid", "Squid", "minecraft:squid", "§7Mực", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerUncommon("dolphin", "Dolphin", "minecraft:dolphin", "§7Cá heo", 0.06f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "10"
                ));
        registerUncommon("phantom", "Phantom", "minecraft:phantom", "§7Ma hàng không", 0.07f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "12"
                ));
        registerUncommon("strider", "Strider", "minecraft:strider", "§7Kẻ băng giá", 0.06f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "8"
                ));
        registerUncommon("axolotl", "Axolotl", "minecraft:axolotl", "§7Tân ước", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "1.0"
                ));
        registerUncommon("frog", "Frog", "minecraft:frog", "§7Ếch", 0.04f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.04"));
        registerUncommon("sniffer", "Sniffer", "minecraft:sniffer", "§7Kẻ sniff", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_FORTUNE_LEVEL, "1"
                ));
        registerUncommon("camel", "Camel", "minecraft:camel", "§7Lạc đà hai bướu", 0.07f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07"));
        registerUncommon("goat", "Goat", "minecraft:goat", "§7Dê núi", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "10"
                ));
        registerUncommon("wandering_trader", "Wandering Trader", "minecraft:wandering_trader", "§7Người buôn bán", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE, "0.05"
                ));
        registerUncommon("trader_llama", "Trader Llama", "minecraft:llama", "§7Lạc đà buôn bán", 0.07f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE, "0.05"
                ));
        registerUncommon("armor_stand", "Armor Stand", "gp:armor_stand", "§7Giá đỡ áo giáp", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "12"
                ));
        registerUncommon("shulker", "Shulker", "minecraft:shulker", "§7Shulker", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "15"
                ));
        registerUncommon("spider", "Spider", "minecraft:spider", "§7Nhện", 0.06f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "8"
                ));
        registerUncommon("endermite", "Endermite", "minecraft:endermite", "§7Ender mite", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "12"
                ));
        registerUncommon("glow_squid", "Glow Squid", "minecraft:squid", "§7Mực phát sáng", 0.05f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_FISHING_LUCK, "20"
                ));
        registerUncommon("zoglin", "Zoglin", "minecraft:zoglin", "§7Zoglin", 0.07f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "18"
                ));
        registerUncommon("hoglin", "Hoglin", "minecraft:hoglin", "§7Hoglin", 0.06f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06"));
        registerUncommon("breeze", "Breeze", "minecraft:breeze", "§7Gió lốc", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "20",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.03"
                ));

        // --- RARE (20 con) ---
        registerRare("dragon", "Ender Dragon", "minecraft:ender_dragon", "§7Rồng đuôi Ender", 0.12f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.12",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.05",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25"
                ));
        registerRare("ghast", "Ghast", "minecraft:ghast", "§7Ghast", 0.10f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "15"
                ));
        registerRare("wither", "Wither", "minecraft:wither", "§7Wither", 0.12f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.12",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "30"
                ));
        registerRare("warden", "Warden", "minecraft:warden", "§7Thần săn", 0.15f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.15",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "20",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "20"
                ));
        registerRare("elder_guardian", "Elder Guardian", "minecraft:guardian", "§7Cá vệ sĩ trưởng thành", 0.10f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "15",
                        GpPetStatSchema.ATTR_FORTUNE_LEVEL, "2"
                ));
        registerRare("blaze", "Blaze", "minecraft:blaze", "§7Blaze", 0.09f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "22"
                ));
        registerRare("magma_cube", "Magma Cube", "minecraft:magma_cube", "§7Đất nung cube", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "10"
                ));
        registerRare("zombie_villager", "Zombie Villager", "minecraft:zombie_villager", "§7Dân làng hóa zombie", 0.07f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "1.5"
                ));
        registerRare("skeleton_horse", "Skeleton Horse", "minecraft:skeleton_horse", "§7Ngựa xương", 0.09f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.09",
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "15"
                ));
        registerRare("stray", "Stray", "minecraft:stray", "§7Xương lạnh", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "12"
                ));
        registerRare("husk", "Husk", "minecraft:husk", "§7Hư vô", 0.07f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "8"
                ));
        registerRare("creeper", "Creeper", "minecraft:creeper", "§7Creeper", 0.10f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25"
                ));
        registerRare("pufferfish", "Pufferfish", "minecraft:pufferfish", "§7Cá cóc", 0.08f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "2.0"
                ));
        registerRare("salmon", "Salmon", "minecraft:salmon", "§7Cá hồi", 0.06f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.06",
                        GpPetStatSchema.ATTR_FISHING_LUCK, "30"
                ));
        registerRare("cod", "Cod", "minecraft:cod", "§7Cá thu", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerRare("clownfish", "Clownfish", "minecraft:clownfish", "§7Cá hề", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerRare("tropical_fish", "Tropical Fish", "minecraft:tropical_fish", "§7Cá nhiệt đới", 0.05f,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05"));
        registerRare("beefsteak", "Beefsteak Boss", "gp:custom_entity", "§7Quái bò sát", 0.10f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10",
                        GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE, "0.08",
                        GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE, "0.08"
                ));
        registerRare("crystal_golem", "Crystal Golem", "gp:custom_entity", "§7Golem pha lê", 0.13f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.13",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "25",
                        GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE, "0.07"
                ));
        registerRare("ancient_wolf", "Ancient Wolf", "minecraft:wolf", "§7Sói thượng cổ", 0.11f,
                Map.of(
                        GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.11",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "15"
                ));
    }

    private static void registerCommon(String typeId, String displayName, String mobType,
                                        String description, float taxReduction,
                                        Map<String, String> extraAttrs) {
        register(typeId, displayName, mobType, GpPetRarity.COMMON, PetRarity.COMMON,
                extraAttrs, description);
    }

    private static void registerUncommon(String typeId, String displayName, String mobType,
                                          String description, float taxReduction,
                                          Map<String, String> extraAttrs) {
        register(typeId, displayName, mobType, GpPetRarity.UNCOMMON, PetRarity.UNCOMMON,
                extraAttrs, description);
    }

    private static void registerRare(String typeId, String displayName, String mobType,
                                      String description, float taxReduction,
                                      Map<String, String> extraAttrs) {
        register(typeId, displayName, mobType, GpPetRarity.RARE, PetRarity.RARE,
                extraAttrs, description);
    }

    private static void register(String typeId, String displayName, String mobType,
                                  GpPetRarity gpRarity, PetRarity coreRarity,
                                  Map<String, String> extraAttrs, String description) {
        Map<String, String> attrs = new LinkedHashMap<>(extraAttrs != null ? extraAttrs : Map.of());
        DEFAULT_PETS.add(new PetConfigEntry(typeId, displayName, mobType, gpRarity, coreRarity,
                attrs, description));
    }

    /** Đăng ký tất cả pet types vào PetService của Core. */
    public static void registerDefaults() {
        var petService = RankQuestAPI.isServiceReady() ? RankQuestAPI.pets() : null;
        if (petService == null) {
            LOGGER.warn("[GachaPet] PetService chưa sẵn sàng — bỏ qua đăng ký defaults.");
            return;
        }
        int count = 0;
        for (var entry : DEFAULT_PETS) {
            try {
                petService.registerPetType(entry.toCorePetType(petService));
                count++;
            } catch (Exception e) {
                LOGGER.warn("[GachaPet] lỗi đăng ký pet '{}': {}",
                        entry.typeId(), e.toString());
            }
        }
        LOGGER.info("[GachaPet] đã đăng ký {} pet types.", count);
    }

    /** Reload lại tất cả pet types (log warning – không thể unregister). */
    public static void reloadDefaults() {
        LOGGER.info("[GachaPet] reload được gọi (không unregister được trong API hiện tại).");
        // Re-register thêm lần nữa – nếu id trùng sẽ throw, nên chỉ log
    }

    /** Entry cấu hình cho một pet type. */
    public record PetConfigEntry(
            String typeId,
            String displayName,
            String mobEntityType,
            GpPetRarity gpRarity,
            PetRarity coreRarity,
            Map<String, String> attributes,
            String description
    ) {
        /** Chuyển sang PetType để register vào Core. */
        public com.rankquest.api.pet.PetType toCorePetType(PetService svc) {
            List<String> abilities = new ArrayList<>();
            abilities.add("follow_owner");
            if (attributes.containsKey(GpPetStatSchema.ATTR_ATTACK_POWER))
                abilities.add("attack_boost");
            if (attributes.containsKey(GpPetStatSchema.ATTR_HEALTH_REGEN))
                abilities.add("health_regen");
            return new com.rankquest.api.pet.PetType(
                    typeId, displayName + " (" + description + ")",
                    coreRarity, 100, abilities);
        }
    }
}
        registerCommon("cat", "Cat", "minecraft:cat", "§7Mèo nhà", 0.04f);
        registerCommon("horse", "Horse", "minecraft:horse", "§7Ngựa", 0.06f);
        registerCommon("rabbit", "Rabbit", "minecraft:rabbit", "§7Thỏ", 0.03f);
        registerCommon("fox", "Fox", "minecraft:fox", "§7Cáo", 0.04f);
        registerCommon("parrot", "Parrot", "minecraft:parrot", "§7Vẹt", 0.03f);
        registerCommon("ocelot", "Ocelot", "minecraft:ocelot", "§7Mèo rừng", 0.04f);
        registerCommon("turtle", "Turtle", "minecraft:turtle", "§7Rùa", 0.03f);
        registerCommon("llama", "Llama", "minecraft:llama", "§7Lạc đà", 0.05f);
        registerCommon("mooshroom", "Mooshroom", "minecraft:mooshroom", "§7Bò nấm", 0.05f);
        registerCommon("pillager", "Pillager", "minecraft:pillager", "§7Kẻ cướp", 0.06f, "attack_power_percent", "0.10");
        registerCommon("villager", "Villager", "minecraft:villager", "§7Dân làng", 0.04f, "mining_efficiency_percent", "0.05");
        registerCommon("iron_golem", "Iron Golem", "minecraft:iron_golem", "§7Golem sắt", 0.08f, "damage_reduction_percent", "0.10");
        registerCommon("snow_golem", "Snow Golem", "minecraft:snow_golem", "§7Golem tuyết", 0.05f, "health_regen_per_sec", "0.5");
        registerCommon("bee", "Bee", "minecraft:bee", "§7Ong", 0.03f, "fishing_luck_percent", "0.15");
        registerCommon("pig", "Pig", "minecraft:pig", "§7Heo", 0.02f);
        registerCommon("cow", "Cow", "minecraft:cow", "§7Bò", 0.03f);
        registerCommon("sheep", "Sheep", "minecraft:sheep", "§7Cừu", 0.02f);
        registerCommon("chicken", "Chicken", "minecraft:chicken", "§7Gà", 0.02f);
        registerCommon("allay", "Allay", "minecraft:allay", "§7Allay", 0.05f, "xp_gain_percent", "0.10");

        // --- UNCOMMON (20 con, rarity CORE = UNCOMMON) ---
        registerUncommon("guardian", "Guardian", "minecraft:guardian", "§7Cá vệ sĩ", 0.07f, "tax_income_reduce_percent", "0.05");
        registerUncommon("squid", "Squid", "minecraft:squid", "§7Mực", 0.05f);
        registerUncommon("dolphin", "Dolphin", "minecraft:dolphin", "§7Cá heo", 0.06f, "movement_speed_percent", "0.10");
        registerUncommon("phantom", "Phantom", "minecraft:phantom", "§7Ma hàng không", 0.07f, "attack_power_percent", "0.12");
        registerUncommon("strider", "Strider", "minecraft:strider", "§7Kẻ băng giá", 0.06f, "movement_speed_percent", "0.08");
        registerUncommon("axolotl", "Axolotl", "minecraft:axolotl", "§7Tân ước", 0.05f, "health_regen_per_sec", "1.0");
        registerUncommon("frog", "Frog", "minecraft:frog", "§7Ếch", 0.04f);
        registerUncommon("sniffer", "Sniffer", "minecraft:sniffer", "§7Kẻ sniff", 0.05f, "fortune_level", "1");
        registerUncommon("camel", "Camel", "minecraft:camel", "§7Lạc đà hai bướu", 0.07f);
        registerUncommon("goat", "Goat", "minecraft:goat", "§7Dê núi", 0.05f, "mining_efficiency_percent", "0.10");
        registerUncommon("wandering_trader", "Wandering Trader", "minecraft:wandering_trader", "§7Người buôn bán", 0.08f, "tax_shop_buy_reduce_percent", "0.05");
        registerUncommon("trader_llama", "Trader Llama", "minecraft:llama", "§7Lạc đà buôn bán", 0.07f, "tax_shop_sell_reduce_percent", "0.05");
        registerUncommon("armor_stand", "Armor Stand", "gp:armor_stand", "§7Giá đỡ áo giáp", 0.05f, "damage_reduction_percent", "0.12");
        registerUncommon("shulker", "Shulker", "minecraft:shulker", "§7Shulker", 0.08f, "attack_power_percent", "0.15");
        registerUncommon("spider", "Spider", "minecraft:spider", "§7Nhện", 0.06f, "mining_efficiency_percent", "0.08");
        registerUncommon("endermite", "Endermite", "minecraft:endermite", "§7Ender mite", 0.05f, "movement_speed_percent", "0.12");
        registerUncommon("glow_squid", "Glow Squid", "minecraft:squid", "§7Mực phát sáng", 0.05f, "fishing_luck_percent", "0.20");
        registerUncommon("zoglin", "Zoglin", "minecraft:zoglin", "§7Zoglin", 0.07f, "attack_power_percent", "0.18");
        registerUncommon("hoglin", "Hoglin", "minecraft:hoglin", "§7Hoglin", 0.06f);
        registerUncommon("breeze", "Breeze", "minecraft:breeze", "§7Gió lốc", 0.08f, "attack_power_percent", "0.20", "tax_general_reduce_percent", "0.03");

        // --- RARE (20 con, rarity CORE = RARE) ---
        registerRare("dragon", "Ender Dragon", "minecraft:ender_dragon", "§7Rồng đuôi Ender", 0.12f, "tax_income_reduce_percent", "0.10", "attack_power_percent", "0.25");
        registerRare("ghast", "Ghast", "minecraft:ghast", "§7Ghast", 0.10f, "damage_reduction_percent", "0.15");
        registerRare("wither", "Wither", "minecraft:wither", "§7Wither", 0.12f, "attack_power_percent", "0.30", "tax_general_reduce_percent", "0.05");
        registerRare("warden", "Warden", "minecraft:warden", "§7Thần săn", 0.15f, "damage_reduction_percent", "0.20", "attack_power_percent", "0.20");
        registerRare("elder_guardian", "Elder Guardian", "minecraft:guardian", "§7Cá vệ sĩ trưởng thành", 0.10f, "mining_efficiency_percent", "0.15", "fortune_level", "2");
        registerRare("blaze", "Blaze", "minecraft:blaze", "§7Blaze", 0.09f, "attack_power_percent", "0.22");
        registerRare("magma_cube", "Magma Cube", "minecraft:magma_cube", "§7Đất nung cube", 0.08f);
        registerRare("zombie_villager", "Zombie Villager", "minecraft:zombie_villager", "§7Dân làng hóa zombie", 0.07f, "health_regen_per_sec", "1.5");
        registerRare("skeleton_horse", "Skeleton Horse", "minecraft:skeleton_horse", "§7Ngựa xương", 0.09f, "movement_speed_percent", "0.15");
        registerRare("stray", "Stray", "minecraft:stray", "§7Xương lạnh", 0.08f, "mining_efficiency_percent", "0.12");
        registerRare("husk", "Husk", "minecraft:husk", "§7Hư vô", 0.07f);
        registerRare("creeper", "Creeper", "minecraft:creeper", "§7Creeper", 0.10f, "attack_power_percent", "0.25");
        registerRare("pufferfish", "Pufferfish", "minecraft:pufferfish", "§7Cá cóc", 0.08f, "health_regen_per_sec", "2.0");
        registerRare("salmon", "Salmon", "minecraft:salmon", "§7Cá hồi", 0.06f, "fishing_luck_percent", "0.30");
        registerRare("cod", "Cod", "minecraft:cod", "§7Cá thu", 0.05f);
        registerRare("clownfish", "Clownfish", "minecraft:clownfish", "§7Cá hề", 0.05f);
        registerRare("tropical_fish", "Tropical Fish", "minecraft:tropical_fish", "§7Cá nhiệt đới", 0.05f);
        registerRare("beefsteak", "Beefsteak Boss", "gp:custom_entity", "§7Quái bò sát", 0.10f, "tax_shop_buy_reduce_percent", "0.08", "tax_shop_sell_reduce_percent", "0.08");
        registerRare("crystal_golem", "Crystal Golem", "gp:custom_entity", "§7Golem pha lê", 0.13f, "damage_reduction_percent", "0.25", "tax_general_reduce_percent", "0.07");
        registerRare("ancient_wolf", "Ancient Wolf", "minecraft:wolf", "§7Sói thượng cổ", 0.11f, "tax_income_reduce_percent", "0.08", "attack_power_percent", "0.15");
    }

    private static void registerCommon(String typeId, String displayName, String mobType,
                                        String description, float taxReduction) {
        register(typeId, displayName, mobType, GpPetRarity.COMMON, CorePetRarity.COMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, String.valueOf(taxReduction),
                        GpPetStatSchema.ATTR_MOVEMENT_SPEED, "0"),
                description);
    }

    private static void registerUncommon(String typeId, String displayName, String mobType,
                                          String description, float taxReduction) {
        register(typeId, displayName, mobType, GpPetRarity.UNCOMMON, CorePetRarity.UNCOMMON,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, String.valueOf(taxReduction)),
                description);
    }

    private static void registerRare(String typeId, String displayName, String mobType,
                                      String description, float taxReduction) {
        register(typeId, displayName, mobType, GpPetRarity.RARE, CorePetRarity.RARE,
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, String.valueOf(taxReduction)),
                description);
    }

    /** Register một pet với nhiều attributes tùy ý. */
    @SafeVarargs
    private static void register(String typeId, String displayName, String mobType,
                                  GpPetRarity gpRarity, CorePetRarity coreRarity,
                                  Map<String, String> extraAttrs, String description,
                                  String... kvPairs) {
        Map<String, String> attrs = new LinkedHashMap<>(extraAttrs);
        // Thêm các cặp key-value bổ sung (ví dụ attack_power_percent=0.10)
        for (int i = 0; i < kvPairs.length; i += 2) {
            if (i + 1 < kvPairs.length) {
                attrs.put(kvPairs[i], kvPairs[i + 1]);
            }
        }
        DEFAULT_PETS.add(new PetConfigEntry(typeId, displayName, mobType, gpRarity, coreRarity, attrs, description));
    }

    /** Đăng ký tất cả pet types vào PetService của Core. */
    public static void registerDefaults() {
        var petService = RankQuestAPI.isServiceReady() ? RankQuestAPI.pets() : null;
        if (petService == null) {
            LOGGER.warn("[GachaPet] PetService chưa sẵn sàng — bỏ qua đăng ký defaults.");
            return;
        }
        int count = 0;
        for (var entry : DEFAULT_PETS) {
            try {
                petService.registerPetType(entry.toCorePetType(petService));
                count++;
            } catch (Exception e) {
                LOGGER.warn("[GachaPet] lỗi đăng ký pet '{}': {}", entry.typeId(), e.toString());
            }
        }
        LOGGER.info("[GachaPet] đã đăng ký {} pet types.", count);
    }

    /** Reload lại tất cả pet types (reset + re-register). */
    public static void reloadDefaults() {
        var petService = RankQuestAPI.isServiceReady() ? RankQuestAPI.pets() : null;
        if (petService == null) return;
        // Không thể unregister PetType trong API hiện tại, chỉ log
        registerDefaults();
    }

    /** Entry cấu hình cho một pet type. */
    public record PetConfigEntry(
            String typeId,
            String displayName,
            String mobEntityType,
            GpPetRarity gpRarity,
            CorePetRarity coreRarity,
            Map<String, String> attributes,
            String description
    ) {
        /** Chuyển sang PetType để register vào Core. */
        public com.rankquest.api.pet.PetType toCorePetType(PetService svc) {
            // Tạo ability IDs dựa trên attributes
            List<String> abilities = new ArrayList<>();
            abilities.add("follow_owner"); // luôn có
            if (attributes.containsKey(GpPetStatSchema.ATTR_ATTACK_POWER)) {
                abilities.add("attack_boost");
            }
            if (attributes.containsKey(GpPetStatSchema.ATTR_HEALTH_REGEN)) {
                abilities.add("health_regen");
            }
            return new com.rankquest.api.pet.PetType(typeId, displayName + " (" + description + ")",
                    coreRarity, 100, abilities);
        }
    }
}
