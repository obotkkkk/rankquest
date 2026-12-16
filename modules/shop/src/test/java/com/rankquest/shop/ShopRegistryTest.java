package com.rankquest.shop;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopRegistryTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ShopEntry entry(String id, int slot) {
        return new ShopEntry(id, "Shop " + id, new ItemStack(Items.CHEST), slot,
                "Mô tả " + id, player -> { });
    }

    @Test
    void registryMaintainsOrderAndRejectsDuplicateIds() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 0));
        registry.registerShop(entry("two", 2));
        assertEquals(List.of("one", "two"),
                registry.getRegisteredShops().stream().map(ShopEntry::id).toList());
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("one", 3)));
        assertEquals(2, registry.getRegisteredShops().size());
        assertTrue(registry.hasShop("one"));
        assertTrue(registry.isRegistered("two"));
        assertFalse(registry.hasShop("missing"));
        assertEquals("one", registry.getShop("one").orElseThrow().id());
        assertTrue(registry.getShop("missing").isEmpty());
    }

    @Test
    void registryRejectsDuplicateSlot() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 0));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("two", 0)));
        assertEquals(1, registry.getRegisteredShops().size());
        assertEquals("one", registry.getShopAtSlot(0).orElseThrow().id());
        assertTrue(registry.getShopAtSlot(1).isEmpty());
    }

    @Test
    void registryRejectsSlotsOutsideZeroToFour() {
        assertThrows(IllegalArgumentException.class, () -> entry("bad", -1));
        assertThrows(IllegalArgumentException.class, () -> entry("bad", 5));
    }

    @Test
    void unregisterFreesIdAndSlot() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 0));
        assertTrue(registry.unregisterShop("one"));
        assertFalse(registry.hasShop("one"));
        assertNull(registry.atSlot(0));
        assertFalse(registry.unregisterShop("one"));
        registry.registerShop(entry("one", 0));
        assertTrue(registry.hasShop("one"));
    }

    @Test
    void builtInVipIsProtectedFromOverwriteAndRemoval() {
        ShopRegistry registry = RankQuestShop.getRegistry();
        ShopEntry vip = registry.getShop(ShopRegistry.VIP_SHOP_ID).orElseThrow();
        assertEquals(ShopRegistry.VIP_SHOP_SLOT, vip.slot());
        assertEquals(1, vip.slot());
        assertNotNull(registry.atSlot(1));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry(ShopRegistry.VIP_SHOP_ID, 2)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("fake-vip", ShopRegistry.VIP_SHOP_SLOT)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.unregisterShop(ShopRegistry.VIP_SHOP_ID));
        assertTrue(registry.hasShop(ShopRegistry.VIP_SHOP_ID));
        assertEquals(ShopRegistry.VIP_SHOP_ID, registry.atSlot(1).id());
    }

    @Test
    void builtInVipRegistrationIsIdempotentOnReload() {
        RankQuestShop.ensureBuiltInShops();
        RankQuestShop.ensureBuiltInShops();
        assertEquals(1, RankQuestShop.getRegistry().getRegisteredShops().stream()
                .filter(e -> e.id().equals(ShopRegistry.VIP_SHOP_ID)).count());
    }

    @Test
    void entryCopiesIconSoExternalMutationDoesNotAffectHub() {
        ItemStack icon = new ItemStack(Items.EMERALD);
        ShopEntry e = new ShopEntry("icon", "Icon", icon, 0, "", player -> { });
        icon.setCount(64);
        assertEquals(1, e.icon().getCount());
        ItemStack read = e.icon();
        read.setCount(32);
        assertEquals(1, e.icon().getCount());
    }

    @Test
    void registeredShopsSnapshotIsImmutable() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 0));
        var snapshot = registry.getRegisteredShops();
        registry.registerShop(entry("two", 2));
        assertEquals(1, snapshot.size());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.add(entry("three", 3)));
    }
}
