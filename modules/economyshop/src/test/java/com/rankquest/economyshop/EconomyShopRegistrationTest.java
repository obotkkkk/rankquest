package com.rankquest.economyshop;

import com.rankquest.shop.ShopEntry;
import com.rankquest.shop.ShopRegistry;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EconomyShopRegistrationTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void registersTwoSlotsAndLeavesSlotFourEmpty() {
        ShopRegistry registry = new ShopRegistry();
        EconomyShopRegistrar.register(registry, LoggerFactory.getLogger("test"));

        ShopEntry itemShop = registry.getShop(EconomyShopRegistrar.ITEM_SHOP_ID).orElseThrow();
        ShopEntry sellShop = registry.getShop(EconomyShopRegistrar.SELL_SHOP_ID).orElseThrow();

        assertEquals(2, itemShop.slot());
        assertEquals(3, sellShop.slot());
        assertEquals(Items.CHEST, itemShop.icon().getItem());
        assertEquals(Items.HOPPER, sellShop.icon().getItem());
        assertNotNull(itemShop.openHandler());
        assertNotNull(sellShop.openHandler());
        assertTrue(registry.getShopAtSlot(4).isEmpty());
        assertEquals(2, registry.getRegisteredShops().size());
    }

    @Test
    void registrationIsIdempotent() {
        ShopRegistry registry = new ShopRegistry();
        EconomyShopRegistrar.register(registry, LoggerFactory.getLogger("test"));
        EconomyShopRegistrar.register(registry, LoggerFactory.getLogger("test"));

        assertEquals(1, registry.getRegisteredShops().stream()
                .filter(e -> e.id().equals(EconomyShopRegistrar.ITEM_SHOP_ID)).count());
        assertEquals(1, registry.getRegisteredShops().stream()
                .filter(e -> e.id().equals(EconomyShopRegistrar.SELL_SHOP_ID)).count());
    }

    @Test
    void occupiedSlotLogsErrorWithoutCrashOrSlotSwitch() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(new ShopEntry(
                "customshop", "§aShop khác", new ItemStack(Items.EMERALD), 2,
                "Chiếm slot 2", player -> { }));

        EconomyShopRegistrar.register(registry, LoggerFactory.getLogger("test"));

        assertEquals("customshop", registry.getShopAtSlot(2).orElseThrow().id());
        assertTrue(registry.getShop(EconomyShopRegistrar.ITEM_SHOP_ID).isEmpty());
        assertEquals(3, registry.getShop(EconomyShopRegistrar.SELL_SHOP_ID).orElseThrow().slot());
        assertTrue(registry.getShopAtSlot(4).isEmpty());
    }
}
