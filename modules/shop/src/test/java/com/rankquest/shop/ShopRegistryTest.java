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
        return entry(id, id, slot);
    }

    private static ShopEntry entry(String name, String id, int slot) {
        return new ShopEntry(id, "Shop " + name, new ItemStack(Items.CHEST), slot,
                "Mô tả " + name, player -> { });
    }

    @Test
    void registryMaintainsOrderAndRejectsDuplicateIds() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 2));
        registry.registerShop(entry("two", 3));
        assertEquals(List.of("one", "two"),
                registry.getRegisteredShops().stream().map(ShopEntry::id).toList());
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("one", 4)));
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
        registry.registerShop(entry("one", 2));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("two", 2)));
        assertEquals(1, registry.getRegisteredShops().size());
        assertEquals("one", registry.getShopAtSlot(2).orElseThrow().id());
        assertTrue(registry.getShopAtSlot(3).isEmpty());
    }

    @Test
    void registryRejectsSlotsOutsideZeroToFour() {
        assertThrows(IllegalArgumentException.class, () -> entry("bad", -1));
        assertThrows(IllegalArgumentException.class, () -> entry("bad", 5));
    }

    @Test
    void externalModulesCanUseSlotsTwoToFourOnly() {
        ShopRegistry registry = new ShopRegistry();
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("rank-overwrite", ShopRegistry.RANK_SHOP_SLOT)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("vip-overwrite", ShopRegistry.VIP_SHOP_SLOT)));
        assertTrue(registry.registerShop(entry("three", 2)));
        assertTrue(registry.registerShop(entry("four", 3)));
        assertTrue(registry.registerShop(entry("five", 4)));
        assertEquals(3, registry.getRegisteredShops().size());
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("fake-rank", "rank", 2)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("fake-vip", ShopRegistry.VIP_SHOP_ID, 3)));
    }

    @Test
    void unregisterFreesIdAndSlot() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 2));
        assertTrue(registry.unregisterShop("one"));
        assertFalse(registry.hasShop("one"));
        assertNull(registry.atSlot(2));
        assertFalse(registry.unregisterShop("one"));
        registry.registerShop(entry("one", 2));
        assertTrue(registry.hasShop("one"));
    }

    @Test
    void builtInRankAndVipAreProtectedFromOverwriteAndRemoval() {
        ShopRegistry registry = RankQuestShop.getRegistry();
        ShopEntry rank = registry.getShop(ShopRegistry.RANK_SHOP_ID).orElseThrow();
        ShopEntry vip = registry.getShop(ShopRegistry.VIP_SHOP_ID).orElseThrow();
        assertEquals(ShopRegistry.RANK_SHOP_SLOT, rank.slot());
        assertEquals(0, rank.slot());
        assertEquals(ShopRegistry.VIP_SHOP_SLOT, vip.slot());
        assertEquals(1, vip.slot());
        assertNotNull(rank.openHandler());
        assertNotNull(vip.openHandler());
        assertNotNull(registry.atSlot(0));
        assertNotNull(registry.atSlot(1));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("fake-rank", ShopRegistry.RANK_SHOP_SLOT)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry(ShopRegistry.RANK_SHOP_ID, 2)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry("fake-vip", ShopRegistry.VIP_SHOP_SLOT)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.registerShop(entry(ShopRegistry.VIP_SHOP_ID, 3)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.unregisterShop(ShopRegistry.RANK_SHOP_ID));
        assertThrows(IllegalArgumentException.class,
                () -> registry.unregisterShop(ShopRegistry.VIP_SHOP_ID));
        assertTrue(registry.hasShop(ShopRegistry.RANK_SHOP_ID));
        assertTrue(registry.hasShop(ShopRegistry.VIP_SHOP_ID));
        assertEquals(ShopRegistry.RANK_SHOP_ID, registry.atSlot(0).id());
        assertEquals(ShopRegistry.VIP_SHOP_ID, registry.atSlot(1).id());
    }

    @Test
    void builtInRegistrationIsIdempotentOnReload() {
        RankQuestShop.ensureBuiltInShops();
        RankQuestShop.ensureBuiltInShops();
        assertEquals(1, RankQuestShop.getRegistry().getRegisteredShops().stream()
                .filter(e -> e.id().equals(ShopRegistry.RANK_SHOP_ID)).count());
        assertEquals(1, RankQuestShop.getRegistry().getRegisteredShops().stream()
                .filter(e -> e.id().equals(ShopRegistry.VIP_SHOP_ID)).count());
    }

    @Test
    void entryCopiesIconSoExternalMutationDoesNotAffectHub() {
        ItemStack icon = new ItemStack(Items.EMERALD);
        ShopEntry e = new ShopEntry("icon", "Icon", icon, 2, "", player -> { });
        icon.setCount(64);
        assertEquals(1, e.icon().getCount());
        ItemStack read = e.icon();
        read.setCount(32);
        assertEquals(1, e.icon().getCount());
    }

    @Test
    void registeredShopsSnapshotIsImmutable() {
        ShopRegistry registry = new ShopRegistry();
        registry.registerShop(entry("one", 2));
        var snapshot = registry.getRegisteredShops();
        registry.registerShop(entry("two", 3));
        assertEquals(1, snapshot.size());
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.add(entry("three", 4)));
    }
}
