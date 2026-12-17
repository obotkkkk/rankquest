package com.rankquest.economyshop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiểm tra dữ liệu mặc định (shop.json v1.8.6 đã migration giá 0.967) đối chiếu registry 1.21.11. */
class DefaultShopDataTest {

    private static EconomyShopConfig config;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        config = EconomyShopConfig.bundled();
    }

    @Test
    void everyItemAndCategoryIconExistsInRegistry() {
        for (ShopCategoryDef cat : config.categories()) {
            Identifier icon = Identifier.tryParse(cat.iconItemId());
            assertNotNull(icon, cat.id());
            assertTrue(BuiltInRegistries.ITEM.get(icon).isPresent(),
                    "Icon danh mục không tồn tại trong 1.21.11: " + cat.iconItemId());
            for (ShopItemDef item : cat.items()) {
                Identifier loc = Identifier.tryParse(item.itemId());
                assertNotNull(loc, item.key());
                assertTrue(BuiltInRegistries.ITEM.get(loc).isPresent(),
                        "Item không tồn tại trong 1.21.11: " + item.itemId());
            }
        }
    }

    @Test
    void everyEnchantmentExistsAndUsesMaxVanillaLevel() throws Exception {
        Map<String, Integer> maxLevels = loadEnchantmentMaxLevels();
        assertFalse(maxLevels.isEmpty(), "Không đọc được dữ liệu phù phép từ jar Minecraft");
        int count = 0;
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.enchantments().isEmpty()) continue;
                assertEquals("minecraft:enchanted_book", item.itemId(),
                        "Chỉ sách phù phép mới có component phù phép: " + item.key());
                for (Map.Entry<String, Integer> e : item.enchantments().entrySet()) {
                    count++;
                    String path = e.getKey().substring(e.getKey().indexOf(':') + 1);
                    Integer max = maxLevels.get(path);
                    assertNotNull(max, "Phù phép không tồn tại trong 1.21.11: " + e.getKey());
                    assertEquals(max, e.getValue(),
                            "Phải dùng cấp tối đa vanilla cho " + e.getKey());
                }
            }
        }
        assertEquals(43, count, "Phải có đủ 43 sách phù phép vanilla cấp tối đa");
    }

    @Test
    void noDuplicateItemComponentAcrossFile() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                assertTrue(seen.add(item.key()), "Trùng item + component: " + item.key());
            }
        }
    }

    @Test
    void forbiddenAndProgressionItemsAreAbsentExceptMigratedLegacyItems() {
        Set<String> absent = Set.of(
                "minecraft:bedrock", "minecraft:spawner", "minecraft:command_block",
                "minecraft:barrier", "minecraft:structure_block", "minecraft:jigsaw",
                "minecraft:light", "minecraft:chain", "minecraft:bamboo_sapling",
                "minecraft:totem_of_undying", "minecraft:elytra", "minecraft:netherite_scrap",
                "minecraft:mace", "minecraft:heavy_core", "minecraft:shulker_shell",
                "minecraft:enchanted_golden_apple");
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                assertFalse(absent.contains(item.itemId()), "Không được bán: " + item.itemId());
                assertFalse(item.itemId().endsWith("_spawn_egg"));
                assertFalse(item.itemId().endsWith("shulker_box"),
                        "Không bán shulker box: " + item.itemId());
            }
        }
        // Chain 1.21.11 dùng iron_chain
        assertNotNull(buyPrices().get("minecraft:iron_chain"));
    }

    @Test
    void enchantedBooksAreBuyOnlyAndUseCorrectCurseIds() {
        ShopCategoryDef books = config.category("enchantments");
        assertNotNull(books);
        assertEquals(43, books.items().size());
        boolean binding = false;
        boolean vanishing = false;
        boolean lunge = false;
        boolean windBurst = false;
        for (ShopItemDef item : books.items()) {
            assertTrue(item.buyEnabled(), "Sách phải mua được: " + item.key());
            assertFalse(item.sellEnabled(), "Sách phù phép chỉ mua, không bán lại: " + item.key());
            assertTrue(item.enchantments().size() == 1, item.key());
            binding |= item.enchantments().containsKey("minecraft:binding_curse");
            vanishing |= item.enchantments().containsKey("minecraft:vanishing_curse");
            lunge |= item.enchantments().containsKey("minecraft:lunge");
            windBurst |= item.enchantments().containsKey("minecraft:wind_burst");
            for (String ench : item.enchantments().keySet()) {
                assertFalse(ench.contains("curse_of_"), "ID phù phép sai: " + ench);
            }
        }
        assertTrue(binding && vanishing && lunge && windBurst);
    }

    @Test
    void diamondBuy1344AndSell1300() {
        Map<String, BigDecimal> buy = buyPrices();
        Map<String, BigDecimal> sell = sellPrices();
        assertDec("1344", buy.get("minecraft:diamond"));
        assertDec("1300", sell.get("minecraft:diamond"));
    }

    @Test
    void allPricesArePositiveFiniteAndEverySellIsLessThanBuyAtRatio0967() {
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.buyEnabled()) {
                    assertTrue(item.buyPrice().signum() > 0, "Giá mua phải > 0: " + item.key());
                    assertFalse(item.buyPrice().toPlainString().contains("E"),
                            "Giá không được ở dạng NaN/Infinity/scientific: " + item.key());
                }
                if (!item.sellEnabled()) continue;
                assertTrue(item.sellPrice().signum() > 0, "Giá bán phải > 0: " + item.key());
                assertTrue(item.sellPrice().compareTo(item.buyPrice()) < 0,
                        "Giá bán phải nhỏ hơn giá mua: " + item.key()
                                + " sell=" + item.sellPrice() + " buy=" + item.buyPrice());
                BigDecimal expected = expectedSell(item.buyPrice());
                assertNotNull(expected, item.key());
                assertEquals(0, expected.compareTo(item.sellPrice()),
                        "Giá bán phải theo công thức round(buy*0.967) và < buy: " + item.key()
                                + " buy=" + item.buyPrice() + " sell=" + item.sellPrice()
                                + " expected=" + expected);
            }
        }
    }

    @Test
    void legacyTenItemsAreMigratedWithCurrentBuyAndConvertedSell() {
        Map<String, BigDecimal> buy = buyPrices();
        Map<String, BigDecimal> sell = sellPrices();
        Map<String, String[]> expected = Map.ofEntries(
                Map.entry("minecraft:coal", new String[]{"50", "48"}),
                Map.entry("minecraft:copper_ingot", new String[]{"73", "71"}),
                Map.entry("minecraft:iron_ingot", new String[]{"134", "130"}),
                Map.entry("minecraft:gold_ingot", new String[]{"213", "206"}),
                Map.entry("minecraft:diamond", new String[]{"1344", "1300"}),
                Map.entry("minecraft:emerald", new String[]{"1008", "975"}),
                Map.entry("minecraft:netherite_ingot", new String[]{"500", "484"}),
                Map.entry("minecraft:cobblestone", new String[]{"9", "8"}),
                Map.entry("minecraft:oak_log", new String[]{"22", "21"}),
                Map.entry("minecraft:wheat", new String[]{"27", "26"}));
        assertEquals(10, expected.size());
        for (Map.Entry<String, String[]> e : expected.entrySet()) {
            assertDec(e.getValue()[0], buy.get(e.getKey()));
            assertDec(e.getValue()[1], sell.get(e.getKey()));
        }
    }

    @Test
    void fastPlusBuyAnchorsUnchanged() {
        Map<String, BigDecimal> buy = buyPrices();
        assertDec("9", buy.get("minecraft:cobblestone"));
        assertDec("22", buy.get("minecraft:oak_log"));
        assertDec("50", buy.get("minecraft:coal"));
        assertDec("73", buy.get("minecraft:copper_ingot"));
        assertDec("134", buy.get("minecraft:iron_ingot"));
        assertDec("213", buy.get("minecraft:gold_ingot"));
        assertDec("1344", buy.get("minecraft:diamond"));
        assertDec("1008", buy.get("minecraft:emerald"));
        assertDec("27", buy.get("minecraft:wheat"));
        assertDec("1008", buy.get("minecraft:golden_apple"));
        assertDec("246", buy.get("minecraft:ender_pearl"));
        assertDec("60", buy.get("minecraft:iron_chain"));
        assertDec("7200", buy.get("minecraft:diamond_helmet"));
        assertDec("11500", buy.get("minecraft:diamond_chestplate"));
        assertDec("10000", buy.get("minecraft:diamond_leggings"));
        assertDec("5800", buy.get("minecraft:diamond_boots"));
        assertDec("850", buy.get("minecraft:enchanted_book|ench=minecraft:sharpness:5,"));
        assertDec("2600", buy.get("minecraft:enchanted_book|ench=minecraft:mending:1,"));
    }

    @Test
    void diamondGearCostsMoreThanIngredients() {
        Map<String, BigDecimal> buy = buyPrices();
        BigDecimal diamond = buy.get("minecraft:diamond");
        assertTrue(buy.get("minecraft:diamond_helmet")
                .compareTo(diamond.multiply(BigDecimal.valueOf(5))) > 0);
        assertTrue(buy.get("minecraft:diamond_chestplate")
                .compareTo(diamond.multiply(BigDecimal.valueOf(8))) > 0);
        assertTrue(buy.get("minecraft:diamond_leggings")
                .compareTo(diamond.multiply(BigDecimal.valueOf(7))) > 0);
        assertTrue(buy.get("minecraft:diamond_boots")
                .compareTo(diamond.multiply(BigDecimal.valueOf(4))) > 0);
    }

    @Test
    void categoriesAndCountsPreserveV186PlusMigratedLegacyItem() {
        List<String> ids = config.categories().stream().map(ShopCategoryDef::id).toList();
        assertEquals(List.of("blocks", "minerals", "farming", "food", "mob_drops",
                "fishing", "redstone", "tools", "decoration", "enchantments"), ids);
        Map<String, Integer> counts = new HashMap<>();
        int total = 0;
        int sellable = 0;
        for (ShopCategoryDef cat : config.categories()) {
            counts.put(cat.id(), cat.items().size());
            total += cat.items().size();
            for (ShopItemDef item : cat.items()) {
                if (item.sellEnabled()) sellable++;
            }
        }
        assertEquals(63, counts.get("blocks"));
        assertEquals(17, counts.get("minerals"), "16 item cũ + netherite_ingot từ sell.json legacy");
        assertEquals(46, counts.get("farming"));
        assertEquals(24, counts.get("food"));
        assertEquals(18, counts.get("mob_drops"));
        assertEquals(10, counts.get("fishing"));
        assertEquals(28, counts.get("redstone"));
        assertEquals(42, counts.get("tools"));
        assertEquals(159, counts.get("decoration"));
        assertEquals(43, counts.get("enchantments"));
        assertEquals(450, total, "Không mất 449 sản phẩm cũ và bổ sung đủ 10 item legacy");
        assertEquals(407, sellable, "Chỉ 43 sách phù phép là mua-only");
    }

    /** Công thức độc lập trong test: round_half_up(buy*0.967), tối đa buy-1. */
    private static BigDecimal expectedSell(BigDecimal buy) {
        BigDecimal target = buy.multiply(new BigDecimal("0.967"))
                .setScale(0, RoundingMode.HALF_UP);
        BigDecimal max = buy.subtract(BigDecimal.ONE).setScale(0, RoundingMode.FLOOR);
        if (max.signum() <= 0) return null;
        return target.compareTo(max) > 0 ? max : target;
    }

    private static void assertDec(String expected, BigDecimal actual) {
        assertNotNull(actual, "Thiếu giá cho " + expected);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "Giá mong đợi " + expected + " nhưng nhận " + actual);
    }

    private static Map<String, BigDecimal> buyPrices() {
        Map<String, BigDecimal> map = new HashMap<>();
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.buyEnabled()) {
                    map.putIfAbsent(item.key(), item.buyPrice());
                }
            }
        }
        return map;
    }

    private static Map<String, BigDecimal> sellPrices() {
        Map<String, BigDecimal> map = new HashMap<>();
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.sellEnabled()) {
                    map.put(item.itemId(), item.sellPrice());
                }
            }
        }
        return map;
    }

    private static Map<String, Integer> loadEnchantmentMaxLevels() throws Exception {
        ClassLoader loader = DefaultShopDataTest.class.getClassLoader();
        Map<String, Integer> out = new HashMap<>();
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                for (String ench : item.enchantments().keySet()) {
                    String path = ench.substring(ench.indexOf(':') + 1);
                    if (out.containsKey(path)) continue;
                    String resource = "data/minecraft/enchantment/" + path + ".json";
                    try (InputStream in = loader.getResourceAsStream(resource)) {
                        if (in == null) continue;
                        JsonObject obj = JsonParser.parseString(
                                new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                        out.put(path, obj.get("max_level").getAsInt());
                    }
                }
            }
        }
        if (out.size() < 43) {
            String[] all = {"aqua_affinity", "bane_of_arthropods", "binding_curse", "blast_protection",
                    "breach", "channeling", "density", "depth_strider", "efficiency", "feather_falling",
                    "fire_aspect", "fire_protection", "flame", "fortune", "frost_walker", "impaling",
                    "infinity", "knockback", "looting", "loyalty", "luck_of_the_sea", "lunge", "lure",
                    "mending", "multishot", "piercing", "power", "projectile_protection", "protection",
                    "punch", "quick_charge", "respiration", "riptide", "sharpness", "silk_touch", "smite",
                    "soul_speed", "sweeping_edge", "swift_sneak", "thorns", "unbreaking", "vanishing_curse",
                    "wind_burst"};
            for (String name : all) {
                if (out.containsKey(name)) continue;
                try (InputStream in = loader.getResourceAsStream("data/minecraft/enchantment/" + name + ".json")) {
                    if (in == null) continue;
                    JsonObject obj = JsonParser.parseString(
                            new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                    out.put(name, obj.get("max_level").getAsInt());
                }
            }
        }
        return out;
    }
}
