package com.rankquest.economyshop;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomyShopConfigTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final String VALID = """
            {
              "schemaVersion": 1,
              "categories": [
                { "id": "ores", "name": "Khoáng sản", "icon": "minecraft:diamond",
                  "items": [
                    { "item": "minecraft:diamond", "buy": "50.00", "sell": "12.50" },
                    { "item": "minecraft:emerald", "buy": "40.00" }
                  ] }
              ]
            }
            """;

    @Test
    void parsesValidConfigAndExposesPrices() {
        EconomyShopConfig config = EconomyShopConfig.fromJson(VALID);
        assertEquals(1, config.categories().size());
        ShopCategoryDef cat = config.category("ores");
        assertNotNull(cat);
        assertEquals("Khoáng sản", cat.name());
        assertEquals(2, cat.items().size());
        ShopItemDef diamond = cat.items().get(0);
        assertEquals(0, new BigDecimal("50").compareTo(diamond.buyPrice()));
        assertEquals(0, new BigDecimal("12.5").compareTo(diamond.sellPrice()));
        ShopItemDef emerald = cat.items().get(1);
        assertTrue(emerald.buyEnabled());
        assertFalse(emerald.sellEnabled());
    }

    @Test
    void rejectsDuplicateItemAndComponent() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [
                      { "item": "minecraft:diamond", "buy": "10" },
                      { "item": "minecraft:diamond", "buy": "12" }
                    ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(json));
    }

    @Test
    void rejectsInvalidItemId() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:not_an_item", "buy": "10" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(json));
    }

    @Test
    void rejectsInvalidPotionId() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:potion", "potion": "minecraft:nope", "buy": "10" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(json));
    }

    @Test
    void rejectsNonPositivePrices() {
        String zero = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "buy": "0" } ] }
                ] }
                """;
        String negative = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "sell": "-1" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(zero));
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(negative));
    }

    @Test
    void rejectsSellGreaterThanOrEqualToBuy() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "buy": "10", "sell": "11" } ] }
                ] }
                """;
        String equal = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "buy": "10", "sell": "10" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(json));
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(equal));
    }

    @Test
    void rejectsNanAndInfinityPrices() {
        String nan = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "buy": "NaN", "sell": "1" } ] }
                ] }
                """;
        String inf = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:diamond", "buy": "10", "sell": "Infinity" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(nan));
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(inf));
    }

    @Test
    void rejectsForbiddenItems() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "a", "name": "A", "icon": "minecraft:stone",
                    "items": [ { "item": "minecraft:bedrock", "buy": "10" } ] }
                ] }
                """;
        assertThrows(IllegalArgumentException.class, () -> EconomyShopConfig.fromJson(json));
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(RuntimeException.class, () -> EconomyShopConfig.fromJson("{ not json"));
    }

    @Test
    void missingFileIsCreatedFromBundledDefaultOnlyOnce(@TempDir Path tempDir) throws Exception {
        EconomyShopConfig config = new EconomyShopConfig(tempDir);
        Path file = tempDir.resolve("economyshop").resolve("shop.json");
        assertTrue(Files.exists(file));
        assertFalse(config.categories().isEmpty());

        // Sửa file của admin -> reload phải dùng bản của admin, không ghi đè.
        String adminJson = VALID;
        Files.writeString(file, adminJson, StandardCharsets.UTF_8);
        assertTrue(config.reload());
        assertEquals(1, config.categories().size());
        assertEquals(adminJson, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void brokenFileKeepsLastValidConfigAndIsNotOverwritten(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("economyshop").resolve("shop.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, VALID, StandardCharsets.UTF_8);
        EconomyShopConfig config = new EconomyShopConfig(tempDir);
        assertEquals(1, config.categories().size());

        String broken = "{ broken";
        Files.writeString(file, broken, StandardCharsets.UTF_8);
        assertFalse(config.reload());
        assertEquals(1, config.categories().size());
        assertEquals("ores", config.categories().get(0).id());
        assertEquals(broken, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void sellPriceOnlyForCleanItems() {
        EconomyShopConfig config = EconomyShopConfig.fromJson(VALID);
        BigDecimal price = config.sellPriceForClean(new ItemStack(Items.DIAMOND));
        assertEquals(0, new BigDecimal("12.5").compareTo(price));

        ItemStack named = new ItemStack(Items.DIAMOND);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Tên riêng"));
        assertNull(config.sellPriceForClean(named));

        assertNull(config.sellPriceForClean(new ItemStack(Items.EMERALD)));
        assertNull(config.sellPriceForClean(new ItemStack(Items.DIRT)));
    }

    @Test
    void potionStackGetsCorrectEffect() {
        String json = """
                { "schemaVersion": 1, "categories": [
                  { "id": "p", "name": "Thuốc", "icon": "minecraft:potion",
                    "items": [ { "item": "minecraft:splash_potion", "potion": "minecraft:strong_healing",
                                 "buy": "25.00" } ] }
                ] }
                """;
        EconomyShopConfig config = EconomyShopConfig.fromJson(json);
        ItemStack stack = ShopStacks.create(config.category("p").items().get(0));
        assertEquals(Items.SPLASH_POTION, stack.getItem());
        var contents = stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
        assertNotNull(contents);
        var expected = BuiltInRegistries.POTION.get(Identifier.parse("minecraft:strong_healing")).orElseThrow();
        assertTrue(contents.is(expected));
    }

    @Test
    void bundledDefaultCoversAllRequiredCategoriesAndIsValid() {
        EconomyShopConfig config = EconomyShopConfig.bundled();
        assertEquals(10, config.categories().size());
        List<String> ids = new ArrayList<>();
        for (ShopCategoryDef cat : config.categories()) {
            ids.add(cat.id());
            assertFalse(cat.items().isEmpty(), "Danh mục rỗng: " + cat.id());
            assertTrue(BuiltInRegistries.ITEM.get(Identifier.parse(cat.iconItemId())).isPresent());
            for (ShopItemDef item : cat.items()) {
                assertTrue(item.buyEnabled() || item.sellEnabled(), item.key());
                if (item.sellEnabled()) {
                    assertTrue(item.sellPrice().compareTo(item.buyPrice()) <= 0, item.key());
                }
            }
        }
        assertEquals(List.of("blocks", "minerals", "farming", "food", "mob_drops",
                "fishing", "redstone", "tools", "decoration", "enchantments"), ids);
        // Sách phù phép chỉ mua, không bán lại
        for (ShopItemDef item : config.category("enchantments").items()) {
            assertFalse(item.sellEnabled(), "Không được bán lại sách phù phép: " + item.key());
        }
    }

    @Test
    void reloadRefreshesPricesWithoutStaleCache(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("economyshop").resolve("shop.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file.resolveSibling(".pricing-v2"), "2\n", StandardCharsets.UTF_8);
        Files.writeString(file, """
                { "schemaVersion": 1, "categories": [
                  { "id": "minerals", "name": "Khoáng sản", "icon": "minecraft:diamond",
                    "items": [ { "item": "minecraft:diamond", "buy": "100", "sell": "97" } ] }
                ] }
                """, StandardCharsets.UTF_8);
        EconomyShopConfig config = new EconomyShopConfig(tempDir);
        assertEquals(0, new BigDecimal("97").compareTo(
                config.sellPriceForClean(new ItemStack(Items.DIAMOND))));

        Files.writeString(file, """
                { "schemaVersion": 1, "categories": [
                  { "id": "minerals", "name": "Khoáng sản", "icon": "minecraft:diamond",
                    "items": [ { "item": "minecraft:diamond", "buy": "200", "sell": "193" } ] }
                ] }
                """, StandardCharsets.UTF_8);
        assertTrue(config.reload());
        assertEquals(0, new BigDecimal("193").compareTo(
                config.sellPriceForClean(new ItemStack(Items.DIAMOND))));
    }

    @Test
    void existingConfigMigratesOnceWithBackupAndKeepsAdminEdits(@TempDir Path tempDir) throws Exception {
        Path configRoot = tempDir.resolve("rankquest");
        Path shop = configRoot.resolve("economyshop").resolve("shop.json");
        Files.createDirectories(shop.getParent());
        String oldJson = """
                { "schemaVersion": 1, "categories": [
                  { "id": "minerals", "name": "Khoáng sản", "icon": "minecraft:diamond",
                    "items": [ { "item": "minecraft:diamond", "buy": "1344", "sell": "296" } ] }
                ] }
                """;
        Files.writeString(shop, oldJson, StandardCharsets.UTF_8);
        EconomyShopConfig config = new EconomyShopConfig(configRoot);
        assertEquals(0, new BigDecimal("1300").compareTo(
                config.sellPriceForClean(new ItemStack(Items.DIAMOND))));
        assertTrue(Files.exists(shop.resolveSibling("shop.json.bak-v1.8.6")));
        assertEquals(oldJson, Files.readString(shop.resolveSibling("shop.json.bak-v1.8.6"),
                StandardCharsets.UTF_8));

        // Sau migration, admin sửa giá tay và reload: không bị migration ghi đè lại.
        String migrated = Files.readString(shop, StandardCharsets.UTF_8);
        String adminEdited = migrated.replace("\"sell\": \"1300\"", "\"sell\": \"1200\"");
        assertFalse(migrated.equals(adminEdited));
        Files.writeString(shop, adminEdited, StandardCharsets.UTF_8);
        assertTrue(config.reload());
        assertEquals(adminEdited, Files.readString(shop, StandardCharsets.UTF_8));
        assertEquals(0, new BigDecimal("1200").compareTo(
                config.sellPriceForClean(new ItemStack(Items.DIAMOND))));
    }
}
