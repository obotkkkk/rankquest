package com.rankquest.shop;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SellTest {
    private SellConfig config(String json) {
        return SellConfig.fromJson(json);
    }

    @Test
    void pricedItemUsesExactDecimalAndCount() {
        SellConfig config = config("{\"schemaVersion\":1,\"items\":{\"minecraft:diamond\":\"12.50\"}}");
        SellEngine engine = new SellEngine(config);

        SellEngine.Plan plan = engine.plan(List.of(new SellEngine.Entry("minecraft:diamond", 4)));

        assertEquals(0, new BigDecimal("50").compareTo(plan.total()));
        assertEquals(4, plan.soldCount());
    }

    @Test
    void unpricedItemIsReturnedAndProducesNoSale() {
        SellConfig config = config("{\"items\":{\"minecraft:diamond\":\"12.50\"}}");
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> entries = List.of(new SellEngine.Entry("minecraft:dirt", 64));

        SellEngine.Outcome outcome = engine.execute("Jok", entries, (name, amount, key) -> true, "test");

        assertTrue(outcome.ok());
        assertEquals(BigDecimal.ZERO, outcome.total());
        assertEquals(64, outcome.returnedCount());
    }

    @Test
    void shulkerKeepsUnsellableItemsAndSellsOnlyPricedItems() {
        SellConfig config = config("{\"items\":{\"minecraft:diamond\":\"12.50\",\"minecraft:emerald\":\"10.00\"}}");
        SellEngine engine = new SellEngine(config);
        List<SellEngine.Entry> shulkerContents = List.of(
                new SellEngine.Entry("minecraft:diamond", 2),
                new SellEngine.Entry("minecraft:dirt", 3),
                new SellEngine.Entry("minecraft:emerald", 1));

        SellEngine.Outcome outcome = engine.execute("Jok", shulkerContents,
                (name, amount, key) -> true, "shulker-test");

        assertTrue(outcome.ok());
        assertEquals(new BigDecimal("35"), outcome.total());
        assertEquals(3, outcome.soldCount());
        assertEquals(3, outcome.returnedCount());
    }

    @Test
    void failedTransactionDoesNotReportACompletedSaleOrLoss() {
        SellConfig config = config("{\"items\":{\"minecraft:diamond\":\"12.50\"}}");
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
        SellConfig config = config("{\"items\":{\"minecraft:diamond\":\"12.50\"},"
                + "\"buy\":{\"minecraft:diamond\":\"50.00\",\"minecraft:cobblestone\":\"0.20\"}}");

        assertEquals(0, new BigDecimal("50").compareTo(config.buyPriceFor("minecraft:diamond")));
        assertEquals(0, new BigDecimal("0.20").compareTo(config.buyPriceFor("minecraft:cobblestone")));
        assertEquals(2, config.buyPrices().size());
    }

    @Test
    void normalShopCategoriesContainConfiguredItems() {
        SellConfig config = config("{\"buy\":{\"minecraft:diamond\":\"50.00\"},"
                + "\"categories\":{\"Khoáng sản\":[\"minecraft:diamond\"]}}");

        assertEquals(List.of("minecraft:diamond"), config.categories().get("Khoáng sản"));
    }

    @Test
    void normalShopCategoryDoesNotExposeUnpricedBuyItem() {
        SellConfig config = config("{\"items\":{\"minecraft:diamond\":\"12.50\"},"
                + "\"buy\":{\"minecraft:dirt\":\"0.10\"},"
                + "\"categories\":{\"Nông sản\":[\"minecraft:dirt\"]}}");

        assertEquals(new BigDecimal("0.10"),
                config.buyPriceFor("minecraft:dirt"));
        assertEquals(List.of("minecraft:dirt"), config.categories().get("Nông sản"));
    }
}
