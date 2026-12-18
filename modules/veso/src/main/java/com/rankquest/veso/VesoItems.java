package com.rankquest.veso;

import java.util.List;
import java.util.Random;

/**
 * Danh sach 400 vat pham hop le, co the kiem duoc trong Minecraft 1.21.11 (pool cua ve so).
 *
 * <p>Quy tac: khong co item ky thuat (air, barrier, command_block, light, ...), khong co
 * item khong kiem duoc (spawner, bedrock, end_portal_frame, ...). Moi id deu duoc kiem tra
 * lai voi registry trong {@code VesoPoolTest}.</p>
 *
 * <p>Muc tieu ngay va 7 o an cua moi ve deu duoc boc tu dung danh sach nay; trung lap
 * duoc phep nen chi can mot {@link List} phang, khong can trong so.</p>
 */
public final class VesoItems {

    /** So o cua mot ve va cung la do dai day muc tieu moi ngay. */
    public static final int SLOTS = 7;

    /** Dung 400 item id, giu nguyen thu tu theo nhom de de doc va de soat. */
    private static final List<String> POOL = List.of(
            // ---- BLOCKS (57) ----
            "minecraft:cobblestone", "minecraft:stone", "minecraft:andesite", "minecraft:diorite",
            "minecraft:granite", "minecraft:deepslate", "minecraft:cobbled_deepslate", "minecraft:tuff",
            "minecraft:calcite", "minecraft:dirt", "minecraft:grass_block", "minecraft:sand",
            "minecraft:red_sand", "minecraft:gravel", "minecraft:clay", "minecraft:mud",
            "minecraft:netherrack", "minecraft:soul_sand", "minecraft:soul_soil", "minecraft:obsidian",
            "minecraft:crying_obsidian", "minecraft:oak_log", "minecraft:spruce_log", "minecraft:birch_log",
            "minecraft:jungle_log", "minecraft:acacia_log", "minecraft:dark_oak_log", "minecraft:mangrove_log",
            "minecraft:cherry_log", "minecraft:bamboo_block", "minecraft:oak_planks", "minecraft:spruce_planks",
            "minecraft:birch_planks", "minecraft:glass", "minecraft:glass_pane", "minecraft:bricks",
            "minecraft:stone_bricks", "minecraft:mossy_cobblestone", "minecraft:terracotta", "minecraft:white_concrete",
            "minecraft:white_wool", "minecraft:packed_ice", "minecraft:blue_ice", "minecraft:moss_block",
            "minecraft:dripstone_block", "minecraft:magma_block", "minecraft:basalt", "minecraft:blackstone",
            "minecraft:polished_blackstone", "minecraft:end_stone", "minecraft:prismarine", "minecraft:dark_prismarine",
            "minecraft:purpur_block", "minecraft:chorus_flower", "minecraft:chorus_fruit", "minecraft:hay_block",
            "minecraft:bone_block",
            // ---- MINERALS (17) ----
            "minecraft:coal", "minecraft:charcoal", "minecraft:raw_iron", "minecraft:iron_ingot",
            "minecraft:raw_copper", "minecraft:copper_ingot", "minecraft:raw_gold", "minecraft:gold_ingot",
            "minecraft:redstone", "minecraft:lapis_lazuli", "minecraft:diamond", "minecraft:emerald",
            "minecraft:quartz", "minecraft:amethyst_shard", "minecraft:flint", "minecraft:glowstone_dust",
            "minecraft:netherite_ingot",
            // ---- FARMING (46) ----
            "minecraft:wheat", "minecraft:wheat_seeds", "minecraft:carrot", "minecraft:potato",
            "minecraft:beetroot", "minecraft:beetroot_seeds", "minecraft:melon_slice", "minecraft:pumpkin",
            "minecraft:sugar_cane", "minecraft:cactus", "minecraft:bamboo", "minecraft:kelp",
            "minecraft:sweet_berries", "minecraft:glow_berries", "minecraft:nether_wart", "minecraft:brown_mushroom",
            "minecraft:red_mushroom", "minecraft:cocoa_beans", "minecraft:apple", "minecraft:egg",
            "minecraft:feather", "minecraft:leather", "minecraft:honeycomb", "minecraft:honey_bottle",
            "minecraft:torchflower_seeds", "minecraft:pitcher_pod", "minecraft:melon", "minecraft:pumpkin_seeds",
            "minecraft:melon_seeds", "minecraft:oak_sapling", "minecraft:spruce_sapling", "minecraft:birch_sapling",
            "minecraft:jungle_sapling", "minecraft:acacia_sapling", "minecraft:dark_oak_sapling", "minecraft:mangrove_propagule",
            "minecraft:cherry_sapling", "minecraft:lily_of_the_valley", "minecraft:dandelion", "minecraft:poppy",
            "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet", "minecraft:oxeye_daisy",
            "minecraft:cornflower", "minecraft:wither_rose",
            // ---- FOOD (24) ----
            "minecraft:bread", "minecraft:baked_potato", "minecraft:cookie", "minecraft:cake",
            "minecraft:pumpkin_pie", "minecraft:mushroom_stew", "minecraft:rabbit_stew", "minecraft:beetroot_soup",
            "minecraft:cooked_beef", "minecraft:cooked_porkchop", "minecraft:cooked_chicken", "minecraft:cooked_mutton",
            "minecraft:cooked_rabbit", "minecraft:golden_carrot", "minecraft:golden_apple", "minecraft:dried_kelp",
            "minecraft:cooked_cod", "minecraft:cooked_salmon", "minecraft:beef", "minecraft:porkchop",
            "minecraft:chicken", "minecraft:mutton", "minecraft:rabbit", "minecraft:poisonous_potato",
            // ---- MOB_DROPS (18) ----
            "minecraft:rotten_flesh", "minecraft:bone", "minecraft:string", "minecraft:spider_eye",
            "minecraft:gunpowder", "minecraft:slime_ball", "minecraft:ender_pearl", "minecraft:blaze_rod",
            "minecraft:blaze_powder", "minecraft:magma_cream", "minecraft:phantom_membrane", "minecraft:rabbit_hide",
            "minecraft:rabbit_foot", "minecraft:prismarine_shard", "minecraft:prismarine_crystals", "minecraft:ink_sac",
            "minecraft:glow_ink_sac", "minecraft:turtle_egg",
            // ---- FISHING (10) ----
            "minecraft:cod", "minecraft:salmon", "minecraft:tropical_fish", "minecraft:pufferfish",
            "minecraft:lily_pad", "minecraft:bowl", "minecraft:fishing_rod", "minecraft:name_tag",
            "minecraft:saddle", "minecraft:bow",
            // ---- REDSTONE (28) ----
            "minecraft:redstone_torch", "minecraft:repeater", "minecraft:comparator", "minecraft:piston",
            "minecraft:sticky_piston", "minecraft:observer", "minecraft:hopper", "minecraft:dispenser",
            "minecraft:dropper", "minecraft:lever", "minecraft:stone_button", "minecraft:tripwire_hook",
            "minecraft:target", "minecraft:daylight_detector", "minecraft:redstone_lamp", "minecraft:tnt",
            "minecraft:note_block", "minecraft:crafter", "minecraft:activator_rail", "minecraft:detector_rail",
            "minecraft:powered_rail", "minecraft:rail", "minecraft:minecart", "minecraft:chest_minecart",
            "minecraft:furnace_minecart", "minecraft:redstone_block", "minecraft:trapped_chest", "minecraft:barrel",
            // ---- TOOLS (42) ----
            "minecraft:wooden_pickaxe", "minecraft:stone_pickaxe", "minecraft:iron_pickaxe", "minecraft:diamond_pickaxe",
            "minecraft:iron_axe", "minecraft:iron_shovel", "minecraft:iron_hoe", "minecraft:shears",
            "minecraft:bucket", "minecraft:water_bucket", "minecraft:lava_bucket", "minecraft:compass",
            "minecraft:clock", "minecraft:lead", "minecraft:experience_bottle", "minecraft:ender_chest",
            "minecraft:chest", "minecraft:crafting_table", "minecraft:furnace", "minecraft:shield",
            "minecraft:crossbow", "minecraft:trident", "minecraft:iron_helmet", "minecraft:iron_chestplate",
            "minecraft:iron_leggings", "minecraft:iron_boots", "minecraft:diamond_helmet", "minecraft:diamond_chestplate",
            "minecraft:diamond_leggings", "minecraft:diamond_boots", "minecraft:anvil", "minecraft:grindstone",
            "minecraft:smithing_table", "minecraft:stonecutter", "minecraft:loom", "minecraft:cartography_table",
            "minecraft:lectern", "minecraft:brewing_stand", "minecraft:cauldron", "minecraft:composter",
            "minecraft:beacon", "minecraft:conduit",
            // ---- DECORATION (141) ----
            "minecraft:torch", "minecraft:lantern", "minecraft:soul_lantern", "minecraft:glowstone",
            "minecraft:sea_lantern", "minecraft:flower_pot", "minecraft:painting", "minecraft:item_frame",
            "minecraft:glow_item_frame", "minecraft:bookshelf", "minecraft:chiseled_bookshelf", "minecraft:white_stained_glass",
            "minecraft:white_stained_glass_pane", "minecraft:white_concrete_powder", "minecraft:sea_pickle", "minecraft:fern",
            "minecraft:large_fern", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush",
            "minecraft:peony", "minecraft:azalea", "minecraft:flowering_azalea", "minecraft:white_terracotta",
            "minecraft:white_glazed_terracotta", "minecraft:orange_wool", "minecraft:orange_stained_glass", "minecraft:orange_stained_glass_pane",
            "minecraft:orange_concrete", "minecraft:orange_concrete_powder", "minecraft:orange_terracotta", "minecraft:orange_glazed_terracotta",
            "minecraft:magenta_wool", "minecraft:magenta_stained_glass", "minecraft:magenta_stained_glass_pane", "minecraft:magenta_concrete",
            "minecraft:magenta_concrete_powder", "minecraft:magenta_terracotta", "minecraft:magenta_glazed_terracotta", "minecraft:light_blue_wool",
            "minecraft:light_blue_stained_glass", "minecraft:light_blue_stained_glass_pane", "minecraft:light_blue_concrete", "minecraft:light_blue_concrete_powder",
            "minecraft:light_blue_terracotta", "minecraft:light_blue_glazed_terracotta", "minecraft:yellow_wool", "minecraft:yellow_stained_glass",
            "minecraft:yellow_stained_glass_pane", "minecraft:yellow_concrete", "minecraft:yellow_concrete_powder", "minecraft:yellow_terracotta",
            "minecraft:yellow_glazed_terracotta", "minecraft:lime_wool", "minecraft:lime_stained_glass", "minecraft:lime_stained_glass_pane",
            "minecraft:lime_concrete", "minecraft:lime_concrete_powder", "minecraft:lime_terracotta", "minecraft:lime_glazed_terracotta",
            "minecraft:pink_wool", "minecraft:pink_stained_glass", "minecraft:pink_stained_glass_pane", "minecraft:pink_concrete",
            "minecraft:pink_concrete_powder", "minecraft:pink_terracotta", "minecraft:pink_glazed_terracotta", "minecraft:gray_wool",
            "minecraft:gray_stained_glass", "minecraft:gray_stained_glass_pane", "minecraft:gray_concrete", "minecraft:gray_concrete_powder",
            "minecraft:gray_terracotta", "minecraft:gray_glazed_terracotta", "minecraft:light_gray_wool", "minecraft:light_gray_stained_glass",
            "minecraft:light_gray_stained_glass_pane", "minecraft:light_gray_concrete", "minecraft:light_gray_concrete_powder", "minecraft:light_gray_terracotta",
            "minecraft:light_gray_glazed_terracotta", "minecraft:cyan_wool", "minecraft:cyan_stained_glass", "minecraft:cyan_stained_glass_pane",
            "minecraft:cyan_concrete", "minecraft:cyan_concrete_powder", "minecraft:cyan_terracotta", "minecraft:cyan_glazed_terracotta",
            "minecraft:purple_wool", "minecraft:purple_stained_glass", "minecraft:purple_stained_glass_pane", "minecraft:purple_concrete",
            "minecraft:purple_concrete_powder", "minecraft:purple_terracotta", "minecraft:purple_glazed_terracotta", "minecraft:blue_wool",
            "minecraft:blue_stained_glass", "minecraft:blue_stained_glass_pane", "minecraft:blue_concrete", "minecraft:blue_concrete_powder",
            "minecraft:blue_terracotta", "minecraft:blue_glazed_terracotta", "minecraft:brown_wool", "minecraft:brown_stained_glass",
            "minecraft:brown_stained_glass_pane", "minecraft:brown_concrete", "minecraft:brown_concrete_powder", "minecraft:brown_terracotta",
            "minecraft:brown_glazed_terracotta", "minecraft:green_wool", "minecraft:green_stained_glass", "minecraft:green_stained_glass_pane",
            "minecraft:green_concrete", "minecraft:green_concrete_powder", "minecraft:green_terracotta", "minecraft:green_glazed_terracotta",
            "minecraft:red_wool", "minecraft:red_stained_glass", "minecraft:red_stained_glass_pane", "minecraft:red_concrete",
            "minecraft:red_concrete_powder", "minecraft:red_terracotta", "minecraft:red_glazed_terracotta", "minecraft:black_wool",
            "minecraft:black_carpet", "minecraft:black_stained_glass", "minecraft:black_stained_glass_pane", "minecraft:black_concrete",
            "minecraft:black_concrete_powder", "minecraft:black_terracotta", "minecraft:black_glazed_terracotta", "minecraft:iron_chain",
            "minecraft:iron_bars", "minecraft:iron_door", "minecraft:iron_trapdoor", "minecraft:oak_door",
            "minecraft:oak_trapdoor", "minecraft:scaffolding", "minecraft:ladder", "minecraft:decorated_pot",
            "minecraft:flowering_azalea_leaves",
            // ---- ENCHANTMENTS (1) ----
            "minecraft:enchanted_book",
            // ---- EXTRA (16) ----
            "minecraft:iron_sword", "minecraft:diamond_sword", "minecraft:diamond_axe", "minecraft:netherite_sword",
            "minecraft:arrow", "minecraft:ender_eye", "minecraft:ghast_tear", "minecraft:paper",
            "minecraft:book", "minecraft:oak_boat", "minecraft:snowball", "minecraft:honey_block",
            "minecraft:slime_block", "minecraft:bell", "minecraft:campfire", "minecraft:firework_rocket"    );

    private VesoItems() {
    }

    /** Pool chi doc; dung 400 phan tu va khong trung id. */
    public static List<String> pool() {
        return POOL;
    }

    public static int size() {
        return POOL.size();
    }

    public static boolean contains(String itemId) {
        return itemId != null && POOL.contains(itemId);
    }

    /** Boc ngau nhien {@code count} item; trung lap duoc phep. */
    public static String[] roll(Random random, int count) {
        int n = Math.max(0, count);
        String[] out = new String[n];
        Random rng = random == null ? new Random() : random;
        for (int i = 0; i < n; i++) {
            out[i] = POOL.get(rng.nextInt(POOL.size()));
        }
        return out;
    }

    /** Boc 7 item cho mot ve / day muc tieu ngay. */
    public static String[] roll(Random random) {
        return roll(random, SLOTS);
    }

    /** Ten hien thi tu id registry, vd "minecraft:diamond" -> "Diamond". */
    public static String displayName(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return "?";
        }
        String path = itemId.contains(":") ? itemId.substring(itemId.indexOf(':') + 1) : itemId;
        String[] words = path.split("_");
        StringBuilder sb = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return sb.toString();
    }
}
