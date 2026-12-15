package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ShopRegistryTest {

    private static ShopCategory category(String id, String title) {
        return new ShopCategory() {
            @Override public String id() { return id; }
            @Override public String title() { return title; }
            @Override public String icon() { return "CHEST"; }
            @Override public List<String> lore() { return List.of(title); }
            @Override public String permission() { return null; }
            @Override public boolean available() { return true; }
            @Override public void open(ServerPlayer player) { }
            @Override public String command() { return null; }
        };
    }

    @Test
    void registryMaintainsOrderAndRejectsDuplicateIds() {
        ShopRegistry registry = new ShopRegistry();
        registry.register(category("one", "Một"));
        registry.register(category("two", "Hai"));
        assertEquals(List.of("one", "two"),
                registry.all().stream().map(ShopCategory::id).toList());
        assertThrows(IllegalArgumentException.class,
                () -> registry.register(category("one", "Trùng")));
    }

    @Test
    void registryLimitsHubToSixAndMapsAllSlots() {
        ShopRegistry registry = new ShopRegistry();
        registry.register(category("one", "Một"));
        registry.register(category("two", "Hai"));
        registry.register(category("three", "Ba"));
        registry.register(category("four", "Bốn"));
        registry.register(category("five", "Năm"));
        registry.register(category("six", "Sáu"));
        assertNotNull(registry.atSlot(11));
        assertEquals("two", registry.atSlot(13).id());
        assertEquals("three", registry.atSlot(15).id());
        assertEquals("four", registry.atSlot(20).id());
        assertEquals("five", registry.atSlot(22).id());
        assertEquals("six", registry.atSlot(24).id());
        assertThrows(IllegalStateException.class,
                () -> registry.register(category("seven", "Bảy")));
        assertNull(registry.atSlot(12));
    }

    @Test
    void emptySlotsRemainFutureShopsWithoutChangingHubCode() {
        ShopRegistry registry = new ShopRegistry();
        registry.register(category("one", "Một"));
        assertEquals("one", registry.atSlot(11).id());
        assertNull(registry.atSlot(13));
        assertNull(registry.atSlot(15));
    }
}
