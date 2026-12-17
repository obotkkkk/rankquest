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
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiểm tra dữ liệu mặc định (shop.json) đối chiếu registry 1.21.11. */
class DefaultShopDataTest {

    private static EconomyShopConfig config;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        config = EconomyShopConfig.bundled();
    }

    @Test
    void everyItemExistsInRegistry() {
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                Identifier loc = Identifier.tryParse(item.itemId());
                assertNotNull(loc, item.key());
                assertTrue(BuiltInRegistries.ITEM.get(loc).isPresent(),
                        "Item không tồn tại trong 1.21.11: " + item.itemId());
            }
        }
    }

    @Test
    void everyPotionExistsInRegistry() {
        int count = 0;
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.potionId() == null) continue;
                count++;
                Identifier loc = Identifier.tryParse(item.potionId());
                assertNotNull(loc, item.potionId());
                assertTrue(BuiltInRegistries.POTION.get(loc).isPresent(),
                        "Thuốc không tồn tại: " + item.potionId());
            }
        }
        assertEquals(18, count);
    }

    @Test
    void everyEnchantmentExistsAndUsesMaxVanillaLevel() throws Exception {
        Map<String, Integer> maxLevels = loadEnchantmentMaxLevels();
        assertFalse(maxLevels.isEmpty(), "Không đọc được dữ liệu phù phép từ jar Minecraft");
        int count = 0;
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.enchantments().isEmpty()) continue;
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
        assertEquals(43, count);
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
    void forbiddenItemsAreAbsent() {
        Set<String> forbidden = Set.of("minecraft:bedrock", "minecraft:spawner", "minecraft:command_block",
                "minecraft:barrier", "minecraft:structure_block", "minecraft:jigsaw", "minecraft:light");
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                assertFalse(forbidden.contains(item.itemId()), "Không được bán: " + item.itemId());
                assertFalse(item.itemId().endsWith("_spawn_egg"));
            }
        }
    }

    @Test
    void requiredPriceAnchorsMatchSpec() {
        Map<String, BigDecimal> buy = buyPrices();
        assertDec("300", buy.get("minecraft:totem_of_undying"));
        assertDec("10", buy.get("minecraft:ender_pearl"));
        assertDec("4", buy.get("minecraft:wind_charge"));
        assertDec("40", buy.get("minecraft:end_crystal"));
        assertDec("60", buy.get("minecraft:golden_apple"));
        assertDec("2000", buy.get("minecraft:enchanted_golden_apple"));
        assertDec("500", buy.get("minecraft:netherite_ingot"));
        assertDec("600", buy.get("minecraft:enchanted_book|ench=minecraft:sharpness:5,"));
        // Mốc lấy từ sell.json cũ
        assertDec("0.20", buy.get("minecraft:cobblestone"));
        assertDec("1", buy.get("minecraft:oak_log"));
        assertDec("1", buy.get("minecraft:coal"));
        assertDec("2.5", buy.get("minecraft:copper_ingot"));
        assertDec("5", buy.get("minecraft:iron_ingot"));
        assertDec("12", buy.get("minecraft:gold_ingot"));
        assertDec("50", buy.get("minecraft:diamond"));
        assertDec("40", buy.get("minecraft:emerald"));
        assertDec("0.5", buy.get("minecraft:wheat"));
    }

    private static void assertDec(String expected, BigDecimal actual) {
        assertNotNull(actual, "Thiếu giá cho " + expected);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                "Giá mong đợi " + expected + " nhưng nhận " + actual);
    }

    @Test
    void sellIsAboutTwentyToTwentyFivePercentOfBuy() {
        Set<String> anchors = Set.of("minecraft:coal", "minecraft:copper_ingot", "minecraft:iron_ingot",
                "minecraft:gold_ingot", "minecraft:diamond", "minecraft:emerald",
                "minecraft:netherite_ingot", "minecraft:cobblestone", "minecraft:oak_log", "minecraft:wheat");
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (!item.sellEnabled()) continue;
                if (anchors.contains(item.itemId())) continue;
                BigDecimal ratio = item.sellPrice().divide(item.buyPrice(), 6, java.math.RoundingMode.HALF_UP);
                double r = ratio.doubleValue();
                assertTrue(r >= 0.199 && r <= 0.251,
                        "Tỉ lệ bán phải khoảng 20-25%: " + item.key() + " ratio=" + r);
            }
        }
    }

    @Test
    void oldSellAnchorsAreKeptExactly() {
        Map<String, BigDecimal> sell = sellPrices();
        Map<String, String> expected = Map.of(
                "minecraft:coal", "0.25", "minecraft:copper_ingot", "0.75",
                "minecraft:iron_ingot", "1.50", "minecraft:gold_ingot", "3.00",
                "minecraft:diamond", "12.50", "minecraft:emerald", "10.00",
                "minecraft:netherite_ingot", "200.00", "minecraft:cobblestone", "0.05",
                "minecraft:oak_log", "0.20", "minecraft:wheat", "0.10");
        for (Map.Entry<String, String> e : expected.entrySet()) {
            assertEquals(0, new BigDecimal(e.getValue()).compareTo(sell.get(e.getKey())), e.getKey());
        }
    }

    @Test
    void diamondAndNetheriteGearCostMoreThanIngredients() {
        Map<String, BigDecimal> buy = buyPrices();
        // Giáp kim cương: 5/8/7/4 kim cương
        assertTrue(buy.get("minecraft:diamond_helmet").compareTo(new BigDecimal("250")) > 0);
        assertTrue(buy.get("minecraft:diamond_chestplate").compareTo(new BigDecimal("400")) > 0);
        assertTrue(buy.get("minecraft:diamond_leggings").compareTo(new BigDecimal("350")) > 0);
        assertTrue(buy.get("minecraft:diamond_boots").compareTo(new BigDecimal("200")) > 0);
        // Giáp netherite: giáp kim cương + 1 netherite ingot (500)
        BigDecimal netherite = buy.get("minecraft:netherite_ingot");
        assertTrue(buy.get("minecraft:netherite_helmet")
                .compareTo(buy.get("minecraft:diamond_helmet").add(netherite)) > 0);
        assertTrue(buy.get("minecraft:netherite_chestplate")
                .compareTo(buy.get("minecraft:diamond_chestplate").add(netherite)) > 0);
        assertTrue(buy.get("minecraft:netherite_leggings")
                .compareTo(buy.get("minecraft:diamond_leggings").add(netherite)) > 0);
        assertTrue(buy.get("minecraft:netherite_boots")
                .compareTo(buy.get("minecraft:diamond_boots").add(netherite)) > 0);
        assertTrue(buy.get("minecraft:netherite_sword")
                .compareTo(buy.get("minecraft:diamond_sword").add(netherite)) > 0);
        assertTrue(buy.get("minecraft:netherite_axe")
                .compareTo(buy.get("minecraft:diamond_axe").add(netherite)) > 0);
    }

    @Test
    void shopItemsArePlainForPvpGear() {
        for (ShopCategoryDef cat : config.categories()) {
            if (!cat.id().equals("pvp_gear") && !cat.id().equals("pvp_items")) continue;
            for (ShopItemDef item : cat.items()) {
                assertTrue(item.enchantments().isEmpty(), "Đồ PvP phải là đồ trơn: " + item.key());
                assertTrue(item.potionId() == null);
            }
        }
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
        // Danh sách phù phép lấy từ chính dữ liệu cấu hình + đọc file JSON tương ứng trong jar Minecraft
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
        // Bổ sung toàn bộ danh sách phù phép vanilla để bắt cả trường hợp ID sai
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
