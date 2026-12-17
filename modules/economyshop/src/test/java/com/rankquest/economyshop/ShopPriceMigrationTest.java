package com.rankquest.economyshop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopPriceMigrationTest {

    private static final List<String> LEGACY_IDS = List.of(
            "minecraft:coal", "minecraft:copper_ingot", "minecraft:iron_ingot",
            "minecraft:gold_ingot", "minecraft:diamond", "minecraft:emerald",
            "minecraft:netherite_ingot", "minecraft:cobblestone", "minecraft:oak_log",
            "minecraft:wheat");

    private static final String LEGACY_SHOP = """
            {
              "schemaVersion": 1,
              "metadata": { "keepMe": "yes", "version": 1 },
              "categories": [
                {
                  "id": "blocks",
                  "name": "Khối xây dựng",
                  "icon": "minecraft:bricks",
                  "permission": "shop.blocks",
                  "items": [
                    { "item": "minecraft:cobblestone", "buy": "9", "sell": "2", "custom": "keep" },
                    { "item": "minecraft:oak_log", "buy": "22", "sell": "5" }
                  ],
                  "extraCategoryField": 123
                },
                {
                  "id": "minerals",
                  "name": "Khoáng sản",
                  "icon": "minecraft:diamond",
                  "items": [
                    { "item": "minecraft:coal", "buy": "50", "sell": "11" },
                    { "item": "minecraft:copper_ingot", "buy": "73", "sell": "16" },
                    { "item": "minecraft:iron_ingot", "buy": "134", "sell": "29" },
                    { "item": "minecraft:gold_ingot", "buy": "213", "sell": "47" },
                    { "item": "minecraft:diamond", "buy": "1344", "sell": "296" },
                    { "item": "minecraft:emerald", "buy": "1008", "sell": "222" }
                  ]
                },
                {
                  "id": "farming",
                  "name": "Nông nghiệp",
                  "icon": "minecraft:wheat",
                  "items": [
                    { "item": "minecraft:wheat", "buy": "27", "sell": "3" }
                  ]
                },
                {
                  "id": "enchantments",
                  "name": "Sách phù phép",
                  "icon": "minecraft:enchanted_book",
                  "items": [
                    { "item": "minecraft:enchanted_book",
                      "enchantments": { "minecraft:sharpness": 5 }, "buy": "850" }
                  ]
                }
              ]
            }
            """;

    private static Path writeLegacyBackup(Path dir) throws Exception {
        Path legacy = dir.resolve("legacy-shop-sell.json");
        try (InputStream in = ShopPriceMigrationTest.class.getClassLoader()
                .getResourceAsStream("legacy-shop-sell.json")) {
            assertNotNull(in, "Thiếu test resource legacy-shop-sell.json");
            Files.write(legacy, in.readAllBytes());
        }
        return legacy;
    }

    @Test
    void roundingFormulaIsExactAndSellNeverReachesBuy() {
        assertEquals(0, new BigDecimal("1300").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("1344"))));
        assertEquals(0, new BigDecimal("484").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("500"))));
        // 9 * 0.967 = 8.703 -> 9 nhưng phải cap còn 8 để nhỏ hơn buy
        assertEquals(0, new BigDecimal("8").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("9"))));
        assertEquals(0, new BigDecimal("4").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("5"))));
        assertEquals(0, new BigDecimal("21").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("22"))));
        assertEquals(0, new BigDecimal("26").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("27"))));
        // 483.5 làm tròn HALF_UP = 484
        assertEquals(0, new BigDecimal("48").compareTo(
                ShopPriceMigration.targetSell(new BigDecimal("50"))));
        assertEquals(null, ShopPriceMigration.targetSell(BigDecimal.ZERO));
        assertEquals(null, ShopPriceMigration.targetSell(new BigDecimal("-5")));
        assertEquals(null, ShopPriceMigration.targetSell(new BigDecimal("1")));
    }

    @Test
    void legacyDataContainsAllTenOldItemsById(@TempDir Path dir) throws Exception {
        Path legacy = writeLegacyBackup(dir);
        JsonObject legacyJson = JsonParser.parseString(Files.readString(legacy)).getAsJsonObject();
        assertEquals(10, legacyJson.getAsJsonObject("items").size());
        Set<String> ids = new HashSet<>();
        for (String id : legacyJson.getAsJsonObject("items").keySet()) {
            ids.add(id.toLowerCase(java.util.Locale.ROOT));
        }
        assertEquals(Set.copyOf(LEGACY_IDS), ids);
        // Migration xác nhận đủ 10 ID legacy (so khớp theo registry ID, không theo tên hiển thị).
        Path shopFile = dir.resolve("shop.json");
        Files.writeString(shopFile, LEGACY_SHOP, StandardCharsets.UTF_8);
        ShopPriceMigration.Result result = ShopPriceMigration.migrateFiles(
                shopFile, legacy, dir.resolve("shop.bak"), dir.resolve(".pricing-v2"));
        assertEquals(1, result.addedLegacyItems());
        assertTrue(Files.readString(shopFile).contains("minecraft:netherite_ingot"));
    }

    @Test
    void migrationConvertsAllSellsPreservesMetadataAddsLegacyAndIsIdempotent(@TempDir Path dir)
            throws Exception {
        Path shopFile = dir.resolve("shop.json");
        Files.writeString(shopFile, LEGACY_SHOP, StandardCharsets.UTF_8);
        byte[] before = Files.readAllBytes(shopFile);
        Path legacy = writeLegacyBackup(dir);
        Path backup = dir.resolve("shop.json.bak-v1.8.6");
        Path marker = dir.resolve(".pricing-v2");

        ShopPriceMigration.Result first = ShopPriceMigration.migrateFiles(
                shopFile, legacy, backup, marker);
        assertTrue(first.changed());
        assertEquals(9, first.updatedSellPrices(), "9 item trong shop có sell và thuộc 10 item legacy");
        assertEquals(1, first.addedLegacyItems(), "Thêm netherite_ingot từ sell.json cũ");
        assertEquals(4, first.categories());
        assertTrue(Files.exists(backup));
        assertTrue(first.backupCreated());
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(backup)),
                "Backup phải giữ nguyên nội dung trước migration");

        JsonObject root = JsonParser.parseString(
                Files.readString(shopFile, StandardCharsets.UTF_8)).getAsJsonObject();
        // Metadata/category/item field lạ phải giữ nguyên
        assertEquals("yes", root.getAsJsonObject("metadata").get("keepMe").getAsString());
        assertEquals(1, root.getAsJsonObject("metadata").get("version").getAsInt());
        JsonObject blocks = root.getAsJsonArray("categories").get(0).getAsJsonObject();
        assertEquals("shop.blocks", blocks.get("permission").getAsString());
        assertEquals(123, blocks.get("extraCategoryField").getAsInt());
        JsonObject cobble = blocks.getAsJsonArray("items").get(0).getAsJsonObject();
        assertEquals("keep", cobble.get("custom").getAsString());
        assertEquals("9", cobble.get("buy").getAsString());
        assertEquals("8", cobble.get("sell").getAsString());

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
        Set<String> foundLegacy = new HashSet<>();
        for (var catEl : root.getAsJsonArray("categories")) {
            JsonObject cat = catEl.getAsJsonObject();
            for (var itemEl : cat.getAsJsonArray("items")) {
                JsonObject item = itemEl.getAsJsonObject();
                String id = item.get("item").getAsString();
                expected.forEach((legacyId, prices) -> {
                    if (!legacyId.equals(id)) return;
                    foundLegacy.add(legacyId);
                    assertEquals(prices[0], item.get("buy").getAsString(), legacyId + " buy");
                    assertEquals(prices[1], item.get("sell").getAsString(), legacyId + " sell");
                });
            }
        }
        assertEquals(Set.copyOf(LEGACY_IDS), foundLegacy);

        // Sách phù phép mua-only không bị tự thêm sell
        JsonObject books = root.getAsJsonArray("categories").get(3).getAsJsonObject();
        JsonObject book = books.getAsJsonArray("items").get(0).getAsJsonObject();
        assertFalse(book.has("sell"));

        // Netherite được thêm vào đúng danh mục legacy "Khoáng sản" -> minerals
        JsonObject minerals = root.getAsJsonArray("categories").get(1).getAsJsonObject();
        assertEquals("minerals", minerals.get("id").getAsString());
        boolean hasNetherite = false;
        for (var itemEl : minerals.getAsJsonArray("items")) {
            JsonObject item = itemEl.getAsJsonObject();
            if ("minecraft:netherite_ingot".equals(item.get("item").getAsString())) {
                hasNetherite = true;
                assertEquals("500", item.get("buy").getAsString());
                assertEquals("484", item.get("sell").getAsString());
            }
        }
        assertTrue(hasNetherite);

        // Không trùng item+component (ID sản phẩm) sau migration
        EconomyShopConfig parsed = EconomyShopConfig.fromJson(Files.readString(shopFile));
        Set<String> keys = new HashSet<>();
        for (ShopCategoryDef cat : parsed.categories()) {
            for (ShopItemDef item : cat.items()) {
                assertTrue(keys.add(item.key()), "Trùng sản phẩm: " + item.key());
            }
        }

        // Chạy lại khi còn marker: không đổi byte/file/backup
        byte[] afterFirst = Files.readAllBytes(shopFile);
        byte[] backupFirst = Files.readAllBytes(backup);
        ShopPriceMigration.Result second = ShopPriceMigration.migrateFiles(
                shopFile, legacy, backup, marker);
        assertFalse(second.changed());
        assertEquals(0, second.updatedSellPrices());
        assertEquals(0, second.addedLegacyItems());
        assertFalse(second.backupCreated());
        assertTrue(java.util.Arrays.equals(afterFirst, Files.readAllBytes(shopFile)));
        assertTrue(java.util.Arrays.equals(backupFirst, Files.readAllBytes(backup)));

        // Bỏ marker rồi chạy lại: phép tính vẫn idempotent, không nhân đôi item/đổi giá lần nữa
        Files.deleteIfExists(marker);
        ShopPriceMigration.Result forcedRerun = ShopPriceMigration.migrateFiles(
                shopFile, legacy, backup, marker);
        assertFalse(forcedRerun.changed());
        assertEquals(0, forcedRerun.updatedSellPrices());
        assertEquals(0, forcedRerun.addedLegacyItems());
        assertFalse(forcedRerun.backupCreated());
        assertTrue(java.util.Arrays.equals(afterFirst, Files.readAllBytes(shopFile)));
        assertTrue(java.util.Arrays.equals(backupFirst, Files.readAllBytes(backup)));
    }

    @Test
    void migrationOfV186BackupKeepsAll449ProductsAndTenCategories(@TempDir Path dir) throws Exception {
        Path backupSource = Path.of("backup/shop-v1.8.6.json");
        if (!Files.exists(backupSource)) {
            backupSource = Path.of("modules/economyshop/backup/shop-v1.8.6.json");
        }
        assertTrue(Files.exists(backupSource), "Thiếu backup shop.json v1.8.6");
        Path shopFile = dir.resolve("shop.json");
        Files.copy(backupSource, shopFile);
        Path legacy = writeLegacyBackup(dir);

        ShopPriceMigration.Result result = ShopPriceMigration.migrateFiles(
                shopFile, legacy, dir.resolve("shop.bak"), dir.resolve(".pricing-v2"));
        assertTrue(result.changed());
        assertEquals(406, result.updatedSellPrices());
        assertEquals(1, result.addedLegacyItems());
        assertEquals(10, result.categories(), "Không mất 10 danh mục v1.8.6");
        assertEquals(450, result.totalItems(), "Không mất 449 sản phẩm cũ + 1 item legacy");

        EconomyShopConfig migrated = EconomyShopConfig.fromJson(
                Files.readString(shopFile, StandardCharsets.UTF_8));
        assertEquals(10, migrated.categories().size());
        java.util.Set<String> keys = new HashSet<>();
        int total = 0;
        for (ShopCategoryDef cat : migrated.categories()) {
            for (ShopItemDef item : cat.items()) {
                total++;
                assertTrue(keys.add(item.key()), "Trùng sản phẩm: " + item.key());
                if (item.sellEnabled()) {
                    assertTrue(item.sellPrice().compareTo(item.buyPrice()) < 0, item.key());
                    assertEquals(0, ShopPriceMigration.targetSell(item.buyPrice())
                            .compareTo(item.sellPrice()), item.key());
                }
            }
        }
        assertEquals(450, total);
        assertEquals(0, new BigDecimal("1344").compareTo(
                migrated.itemByKey("minecraft:diamond").buyPrice()));
        assertEquals(0, new BigDecimal("1300").compareTo(
                migrated.itemByKey("minecraft:diamond").sellPrice()));
        assertNotNull(migrated.itemByKey("minecraft:netherite_ingot"));
        for (String legacyId : LEGACY_IDS) {
            boolean found = false;
            for (ShopCategoryDef cat : migrated.categories()) {
                for (ShopItemDef item : cat.items()) {
                    if (legacyId.equals(item.itemId())) {
                        found = true;
                        assertTrue(item.buyEnabled());
                        assertTrue(item.sellEnabled());
                    }
                }
            }
            assertTrue(found, "Thiếu item legacy: " + legacyId);
        }
    }

    @Test
    void migrationWithoutLegacyFileStillConvertsPrices(@TempDir Path dir) throws Exception {
        Path shopFile = dir.resolve("shop.json");
        Files.writeString(shopFile, LEGACY_SHOP, StandardCharsets.UTF_8);
        ShopPriceMigration.Result result = ShopPriceMigration.migrateFiles(
                shopFile, dir.resolve("missing-sell.json"),
                dir.resolve("shop.bak"), dir.resolve(".pricing-v2"));
        assertTrue(result.changed());
        assertEquals(0, result.addedLegacyItems());
        JsonObject root = JsonParser.parseString(Files.readString(shopFile)).getAsJsonObject();
        JsonObject minerals = root.getAsJsonArray("categories").get(1).getAsJsonObject();
        boolean hasDiamond = false;
        for (var itemEl : minerals.getAsJsonArray("items")) {
            JsonObject item = itemEl.getAsJsonObject();
            if ("minecraft:diamond".equals(item.get("item").getAsString())) {
                hasDiamond = true;
                assertEquals("1344", item.get("buy").getAsString());
                assertEquals("1300", item.get("sell").getAsString());
            }
        }
        assertTrue(hasDiamond);
    }
}
