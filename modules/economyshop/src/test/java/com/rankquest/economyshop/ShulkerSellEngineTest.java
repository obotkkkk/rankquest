package com.rankquest.economyshop;

import net.minecraft.SharedConstants;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShulkerSellEngineTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ItemStack shulkerWith(ItemStack... contents) {
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(contents)));
        return shulker;
    }

    private static List<ItemStack> contentsOf(ItemStack shulker) {
        List<ItemStack> out = new ArrayList<>();
        ItemContainerContents contents = shulker.get(DataComponents.CONTAINER);
        if (contents == null) return out;
        NonNullList<ItemStack> slots = NonNullList.withSize(27, ItemStack.EMPTY);
        contents.copyInto(slots);
        for (ItemStack stack : slots) {
            if (!stack.isEmpty()) out.add(stack.copy());
        }
        return out;
    }

    private static EconomyShopConfig config(String itemsJson) {
        return EconomyShopConfig.fromJson("{\"schemaVersion\":1,\"categories\":[{\"id\":\"test\","
                + "\"name\":\"Test\",\"icon\":\"minecraft:chest\",\"items\":" + itemsJson + "}]}");
    }

    @Test
    void exampleSellsEligibleContentsAndPreservesUnsellableDirtInsideShulker() {
        EconomyShopConfig config = config("["
                + "{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"},"
                + "{\"item\":\"minecraft:emerald\",\"buy\":\"40\",\"sell\":\"10.00\"}]");
        ItemStack dirt = new ItemStack(Items.DIRT, 16);
        dirt.set(DataComponents.CUSTOM_NAME, Component.literal("Đất giữ lại"));
        ItemStack shulker = shulkerWith(
                new ItemStack(Items.DIAMOND, 32),
                dirt,
                new ItemStack(Items.EMERALD, 5));

        ShulkerSellEngine engine = new ShulkerSellEngine(config);
        ShulkerSellEngine.Plan plan = engine.plan(shulker);

        assertTrue(plan.valid());
        assertTrue(plan.hasSale());
        assertEquals(0, new BigDecimal("450").compareTo(plan.total()));
        assertEquals(37, plan.soldCount());
        assertEquals(32, plan.soldByItem().get("minecraft:diamond"));
        assertEquals(5, plan.soldByItem().get("minecraft:emerald"));
        assertFalse(plan.soldByItem().containsKey("minecraft:dirt"));

        ItemStack updated = plan.updatedShulker();
        assertNotNull(updated);
        assertTrue(SellSupport.isShulker(updated));
        assertEquals(1, updated.getCount());
        List<ItemStack> remaining = contentsOf(updated);
        assertEquals(1, remaining.size());
        assertEquals(Items.DIRT, remaining.get(0).getItem());
        assertEquals(16, remaining.get(0).getCount());
        assertEquals(Component.literal("Đất giữ lại"),
                remaining.get(0).get(DataComponents.CUSTOM_NAME));

        assertEquals(3, contentsOf(shulker).size());
        assertEquals(32, contentsOf(shulker).get(0).getCount());
    }

    @Test
    void allContentsSoldKeepsEmptyShulkerBoxInsteadOfDeletingIt() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        ItemStack shulker = shulkerWith(new ItemStack(Items.DIAMOND, 4));

        ShulkerSellEngine.Plan plan = new ShulkerSellEngine(config).plan(shulker);

        assertTrue(plan.hasSale());
        assertEquals(0, new BigDecimal("50").compareTo(plan.total()));
        ItemStack updated = plan.updatedShulker();
        assertNotNull(updated);
        assertFalse(updated.isEmpty());
        assertEquals(1, updated.getCount());
        assertTrue(SellSupport.isShulker(updated));
        assertTrue(contentsOf(updated).isEmpty());
    }

    @Test
    void shulkerBoxItselfIsNeverSoldEvenWhenConfiguredWithPrice() {
        EconomyShopConfig config = config("["
                + "{\"item\":\"minecraft:shulker_box\",\"buy\":\"2000\",\"sell\":\"1000\"},"
                + "{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        ItemStack dirtOnly = shulkerWith(new ItemStack(Items.DIRT, 2));
        ShulkerSellEngine engine = new ShulkerSellEngine(config);

        ShulkerSellEngine.Plan noSale = engine.plan(dirtOnly);
        assertTrue(noSale.valid());
        assertFalse(noSale.hasSale());
        assertEquals(BigDecimal.ZERO, noSale.total());
        assertEquals(1, contentsOf(noSale.updatedShulker()).size());

        ItemStack mixed = shulkerWith(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.DIRT, 3));
        ShulkerSellEngine.Plan plan = engine.plan(mixed);
        assertTrue(plan.hasSale());
        assertEquals(0, new BigDecimal("25").compareTo(plan.total()));
        List<ItemStack> remaining = contentsOf(plan.updatedShulker());
        assertEquals(1, remaining.size());
        assertEquals(Items.DIRT, remaining.get(0).getItem());
        assertEquals(3, remaining.get(0).getCount());
    }

    @Test
    void nestedShulkerIsProcessedRecursivelyWithoutSellingEitherBox() {
        EconomyShopConfig config = config("["
                + "{\"item\":\"minecraft:shulker_box\",\"buy\":\"2000\",\"sell\":\"1000\"},"
                + "{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"},"
                + "{\"item\":\"minecraft:emerald\",\"buy\":\"40\",\"sell\":\"10.00\"}]");
        ItemStack inner = shulkerWith(new ItemStack(Items.DIAMOND, 2), new ItemStack(Items.DIRT, 4));
        ItemStack outer = shulkerWith(inner, new ItemStack(Items.EMERALD, 1));

        ShulkerSellEngine.Plan plan = new ShulkerSellEngine(config).plan(outer);

        assertTrue(plan.hasSale());
        assertEquals(0, new BigDecimal("35").compareTo(plan.total()));
        List<ItemStack> outerRemaining = contentsOf(plan.updatedShulker());
        assertEquals(1, outerRemaining.size());
        ItemStack innerRemaining = outerRemaining.get(0);
        assertTrue(SellSupport.isShulker(innerRemaining));
        List<ItemStack> innerContents = contentsOf(innerRemaining);
        assertEquals(1, innerContents.size());
        assertEquals(Items.DIRT, innerContents.get(0).getItem());
        assertEquals(4, innerContents.get(0).getCount());
    }

    @Test
    void applyingPlanUpdatesOnlyContainerAndKeepsOuterShulkerData() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        ItemStack shulker = shulkerWith(new ItemStack(Items.DIAMOND, 1), new ItemStack(Items.DIRT, 5));
        shulker.set(DataComponents.CUSTOM_NAME, Component.literal("Hộp của tôi"));

        ShulkerSellEngine.Plan plan = new ShulkerSellEngine(config).plan(shulker);
        assertTrue(plan.hasSale());
        SellSupport.replaceItemData(shulker, plan.updatedShulker());

        assertEquals(Component.literal("Hộp của tôi"), shulker.get(DataComponents.CUSTOM_NAME));
        List<ItemStack> remaining = contentsOf(shulker);
        assertEquals(1, remaining.size());
        assertEquals(Items.DIRT, remaining.get(0).getItem());
        assertEquals(5, remaining.get(0).getCount());
    }

    @Test
    void shulkerColorIsPreserved() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        ItemStack shulker = new ItemStack(Items.RED_SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
                List.of(new ItemStack(Items.DIAMOND, 1), new ItemStack(Items.DIRT, 2))));
        ShulkerSellEngine.Plan plan = new ShulkerSellEngine(config).plan(shulker);
        assertTrue(plan.hasSale());
        assertEquals(Items.RED_SHULKER_BOX, plan.updatedShulker().getItem());
        List<ItemStack> remaining = contentsOf(plan.updatedShulker());
        assertEquals(1, remaining.size());
        assertEquals(Items.DIRT, remaining.get(0).getItem());
    }

    @Test
    void invalidOrNonShulkerItemsAreRejectedBeforeAnyMutation() {
        EconomyShopConfig config = config("[{\"item\":\"minecraft:diamond\",\"buy\":\"50\",\"sell\":\"12.50\"}]");
        ShulkerSellEngine engine = new ShulkerSellEngine(config);

        ShulkerSellEngine.Plan nonShulker = engine.plan(new ItemStack(Items.DIAMOND, 2));
        assertFalse(nonShulker.valid());
        assertFalse(nonShulker.hasSale());

        ShulkerSellEngine.Plan empty = engine.plan(ItemStack.EMPTY);
        assertFalse(empty.valid());
    }
}
