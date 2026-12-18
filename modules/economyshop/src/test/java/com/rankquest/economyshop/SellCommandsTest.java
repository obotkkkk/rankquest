package com.rankquest.economyshop;

import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test luồng giá của /sellhand và /sellgui: chỉ đọc economyshop/shop.json. */
class SellCommandsTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static final String SHOP_JSON = """
            {
              "schemaVersion": 1,
              "categories": [
                { "id": "minerals", "name": "Khoáng sản", "icon": "minecraft:diamond",
                  "items": [
                    { "item": "minecraft:diamond", "buy": "1344", "sell": "1300" },
                    { "item": "minecraft:emerald", "buy": "1008", "sell": "975" }
                  ] },
                { "id": "enchantments", "name": "Sách phù phép", "icon": "minecraft:enchanted_book",
                  "items": [
                    { "item": "minecraft:enchanted_book",
                      "enchantments": { "minecraft:sharpness": 5 }, "buy": "850" }
                  ] }
              ]
            }
            """;

    private static final String LEGACY_SELL_JSON = """
            {
              "schemaVersion": 1,
              "items": {
                "minecraft:diamond": "12.50",
                "minecraft:emerald": "10.00",
                "minecraft:coal": "0.25"
              }
            }
            """;

    private static EconomyShopConfig configWithLegacyFile(Path base) throws Exception {
        Path shop = base.resolve("economyshop").resolve("shop.json");
        Files.createDirectories(shop.getParent());
        Files.writeString(shop, SHOP_JSON, StandardCharsets.UTF_8);
        // Đánh dấu đã migration để test chỉ kiểm tra giao dịch đọc shop.json, không chạy migration.
        Files.writeString(shop.resolveSibling(ShopPriceMigration.MARKER_FILE), "2\n",
                StandardCharsets.UTF_8);
        Path legacy = base.resolve("shop").resolve("sell.json");
        Files.createDirectories(legacy.getParent());
        Files.writeString(legacy, LEGACY_SELL_JSON, StandardCharsets.UTF_8);
        return new EconomyShopConfig(base);
    }

    @Test
    void sellHandReadsEconomyShopJsonNotLegacySellJson(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));
        ItemStack hand = new ItemStack(Items.DIAMOND, 5);

        SellEngine.Plan plan = SellCommands.planHeld(config, hand);

        assertEquals(5, plan.soldCount());
        assertEquals(0, new BigDecimal("6500").compareTo(plan.total()),
                "5 diamond phải bán theo giá 1300 của shop.json, không phải 12.50 của sell.json cũ");
        // Nếu đọc nhầm sell.json cũ sẽ ra 62.5
        assertFalse(new BigDecimal("62.5").compareTo(plan.total()) == 0);
    }

    @Test
    void sellHandHandlesEmptyUnpricedBuyOnlyNamedAndZeroCount(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));

        assertEquals(0, SellCommands.planHeld(config, ItemStack.EMPTY).soldCount());
        assertEquals(0, SellCommands.planHeld(config, new ItemStack(Items.DIRT, 64)).soldCount(),
                "Vật phẩm không có trong bảng giá không được bán");
        assertEquals(0, SellCommands.planHeld(config, new ItemStack(Items.ENCHANTED_BOOK)).soldCount(),
                "Sách phù phép chỉ mua, không được bán");
        ItemStack named = new ItemStack(Items.DIAMOND, 3);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Tên riêng"));
        assertEquals(0, SellCommands.planHeld(config, named).soldCount(),
                "Item có custom name/component không được bán");
        ItemStack zero = new ItemStack(Items.DIAMOND, 0);
        assertTrue(zero.isEmpty());
        assertEquals(0, SellCommands.planHeld(config, zero).soldCount());
    }

    @Test
    void sellGuiPreviewReadsEconomyShopJsonAndUsesExactTotal(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));
        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 2);
        namedDiamond.set(DataComponents.CUSTOM_NAME, Component.literal("Không bán"));
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                List.of(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.DIRT, 9))));

        ItemSellGui.SellPreview preview = ItemSellGui.preview(config, List.of(
                new ItemStack(Items.DIAMOND, 3),
                new ItemStack(Items.EMERALD, 2),
                new ItemStack(Items.DIRT, 64),
                namedDiamond,
                new ItemStack(Items.ENCHANTED_BOOK),
                shulker));

        // diamond 3*1300 + emerald 2*975 + diamond trong shulker 2*1300 = 3900+1950+2600
        assertEquals(0, new BigDecimal("8450").compareTo(preview.total()));
        assertEquals(7, preview.count());
    }

    @Test
    void sellAllTotalsEveryPricedStackAndReturnsUnsellable(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> inventory = List.of(
                new SellEngine.Entry("minecraft:diamond", 3),
                new SellEngine.Entry("minecraft:emerald", 2),
                new SellEngine.Entry("minecraft:dirt", 64));

        SellEngine.Plan plan = engine.plan(inventory);
        assertEquals(0, new BigDecimal("5850").compareTo(plan.total()));
        assertEquals(5, plan.soldCount());

        // Số lượng lớn (2304 diamond) không tràn số/không sai tổng
        SellEngine.Plan large = engine.plan(List.of(
                new SellEngine.Entry("minecraft:diamond", 2304)));
        assertEquals(2304, large.soldCount());
        assertEquals(0, new BigDecimal("2995200").compareTo(large.total()));

        // Số lượng 0 không tạo giao dịch
        SellEngine.Plan zero = engine.plan(List.of(
                new SellEngine.Entry("minecraft:diamond", 0)));
        assertEquals(0, zero.soldCount());
        assertEquals(BigDecimal.ZERO, zero.total());

        SellEngine.Outcome outcome = engine.execute("Jok", inventory,
                (name, amount, key) -> true, "sellall:test");
        assertTrue(outcome.ok());
        assertEquals(0, new BigDecimal("5850").compareTo(outcome.total()));
        assertEquals(5, outcome.soldCount());
        assertEquals(64, outcome.returnedCount());
    }

    @Test
    void failedSaleDoesNotChangeBalanceAndRetrySameKeyPaysOnce(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest-db").resolve("rankquest"));
        db.init();
        try {
            EconomyManager eco = new EconomyManager(db);
            SellEngine engine = new SellEngine(config);
            List<SellEngine.Entry> hand = List.of(new SellEngine.Entry("minecraft:diamond", 5));

            SellEngine.Outcome failed = engine.execute("Jok", hand,
                    (name, amount, key) -> false, "sellhand:fail");
            assertFalse(failed.ok());
            assertEquals(0, failed.soldCount());
            assertEquals(0, BigDecimal.ZERO.compareTo(eco.balanceDecimalSync("Jok")));

            SellEngine.EconomyGateway gateway = (name, amount, key) ->
                    eco.addDecimalSync(name, amount, SellCommands.REASON_SELL, key, name).ok();
            String key = "shop.sell.eco:jok:hand:5:fixed";
            SellEngine.Outcome first = engine.execute("Jok", hand, gateway, key);
            assertTrue(first.ok());
            assertEquals(0, new BigDecimal("6500").compareTo(eco.balanceDecimalSync("Jok")));

            // Gọi lại cùng idempotency key: không trả tiền lần 2
            SellEngine.Outcome retry = engine.execute("Jok", hand, gateway, key);
            assertTrue(retry.ok());
            assertEquals(0, new BigDecimal("6500").compareTo(eco.balanceDecimalSync("Jok")),
                    "Không được thanh toán hai lần cho cùng giao dịch");
        } finally {
            db.close();
        }
    }

    @Test
    void legacySellFileDoesNotAffectMigratedShopConfigAfterReload(@TempDir Path dir) throws Exception {
        Path configRoot = dir.resolve("rankquest");
        EconomyShopConfig config = configWithLegacyFile(configRoot);
        Path shopFile = configRoot.resolve("economyshop").resolve("shop.json");
        byte[] before = Files.readAllBytes(shopFile);
        assertTrue(config.reload());
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(shopFile)),
                "shop.json đã migrated không bị ghi đè bởi sell.json cũ");
        assertEquals(0, new BigDecimal("1300").compareTo(
                config.sellPriceForClean(new ItemStack(Items.DIAMOND))));
    }

    @Test
    void sellAllOnlyTargetsTheItemTypeInMainHand(@TempDir Path dir) throws Exception {
        EconomyShopConfig config = configWithLegacyFile(dir.resolve("rankquest"));

        SellCommands.SellAllChoice diamond = SellCommands.selectSellAll(
                config, new ItemStack(Items.DIAMOND, 5));
        assertEquals("minecraft:diamond", diamond.itemId(), "Chỉ bán đúng loại đang cầm");
        assertEquals(null, diamond.error());

        SellCommands.SellAllChoice emerald = SellCommands.selectSellAll(
                config, new ItemStack(Items.EMERALD, 2));
        assertEquals("minecraft:emerald", emerald.itemId());
        assertFalse("minecraft:diamond".equals(emerald.itemId()),
                "Không được bán lẫn các loại khác trong túi");

        SellCommands.SellAllChoice emptyHand = SellCommands.selectSellAll(config, ItemStack.EMPTY);
        assertEquals(null, emptyHand.itemId(), "Tay trống thì không bán gì");
        assertNotNull(emptyHand.error());

        SellCommands.SellAllChoice unsellable = SellCommands.selectSellAll(
                config, new ItemStack(Items.DIRT, 64));
        assertEquals(null, unsellable.itemId(), "Vật phẩm không có giá thì không bán");
        assertNotNull(unsellable.error());

        ItemStack named = new ItemStack(Items.DIAMOND, 2);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Tên riêng"));
        assertEquals(null, SellCommands.selectSellAll(config, named).itemId());

        // Shulker box vẫn được chọn (bán nội dung có giá bên trong)
        assertEquals("minecraft:shulker_box", SellCommands.selectSellAll(
                config, new ItemStack(Items.SHULKER_BOX)).itemId());
    }
}
