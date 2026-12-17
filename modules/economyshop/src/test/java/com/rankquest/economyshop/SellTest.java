package com.rankquest.economyshop;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SellTest {
    private EconomyShopConfig config(String itemsJson) {
        return EconomyShopConfig.fromJson("{\"schemaVersion\":1,\"categories\":[{\"id\":\"test\","
                + "\"name\":\"Test\",\"icon\":\"minecraft:chest\",\"items\":" + itemsJson + "}]}");
    }

    @Test
    void pricedItemUsesExactDecimalAndCount() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        SellEngine engine = new SellEngine(config);

        SellEngine.Plan plan = engine.plan(List.of(new SellEngine.Entry("minecraft:diamond", 4)));

        assertEquals(0, new BigDecimal("50").compareTo(plan.total()));
        assertEquals(4, plan.soldCount());
    }

    @Test
    void unpricedItemIsReturnedAndProducesNoSale() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> entries = List.of(new SellEngine.Entry("minecraft:dirt", 64));

        SellEngine.Outcome outcome = engine.execute("Jok", entries, (name, amount, key) -> true, "test");

        assertTrue(outcome.ok());
        assertEquals(BigDecimal.ZERO, outcome.total());
        assertEquals(64, outcome.returnedCount());
    }

    @Test
    void shulkerKeepsUnsellableItemsAndSellsOnlyPricedItems() {
        EconomyShopConfig config = config("["
                + "{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"},"
                + "{\"item\":\"minecraft:emerald\",\"buy\":\"40\",\"sell\":\"10.00\"}]");
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> shulkerContents = List.of(
                new SellEngine.Entry("minecraft:diamond", 2),
                new SellEngine.Entry("minecraft:dirt", 3),
                new SellEngine.Entry("minecraft:emerald", 1));

        SellEngine.Outcome outcome = engine.execute("Jok", shulkerContents,
                (name, amount, key) -> true, "shulker-test");

        assertTrue(outcome.ok());
        assertEquals(0, new BigDecimal("35").compareTo(outcome.total()));
        assertEquals(3, outcome.soldCount());
        assertEquals(3, outcome.returnedCount());
    }

    @Test
    void failedTransactionDoesNotReportACompletedSaleOrLoss() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> inventory = new ArrayList<>(
                List.of(new SellEngine.Entry("minecraft:diamond", 2)));
        int before = inventory.get(0).count();

        SellEngine.Outcome outcome = engine.execute("Jok", inventory,
                (name, amount, key) -> false, "failed-test");

        assertFalse(outcome.ok());
        assertEquals(0, outcome.soldCount());
        assertEquals(before, inventory.get(0).count());
    }

    @Test
    void normalShopBuyConfigUsesExactDecimal() {
        EconomyShopConfig config = config("["
                + "{\"item\":\"minecraft:diamond\",\"buy\":\"50.00\",\"sell\":\"12.50\"},"
                + "{\"item\":\"minecraft:cobblestone\",\"buy\":\"0.20\",\"sell\":\"0.05\"}]");

        assertEquals(0, new BigDecimal("50").compareTo(
                config.category("test").items().get(0).buyPrice()));
        assertEquals(0, new BigDecimal("0.20").compareTo(
                config.category("test").items().get(1).buyPrice()));
        assertEquals(2, config.category("test").items().size());
    }

    @Test
    void normalShopCategoriesContainConfiguredItems() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50.00\"}]");

        assertEquals(List.of("minecraft:diamond"),
                config.category("test").items().stream().map(ShopItemDef::itemId).toList());
    }
}
