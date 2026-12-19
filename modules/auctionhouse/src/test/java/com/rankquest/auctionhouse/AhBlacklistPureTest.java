package com.rankquest.auctionhouse;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Test blacklist thuần - không cần server (dùng tag component trực tiếp). */
class AhBlacklistPureTest {

    @org.junit.jupiter.api.BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private AhConfig cfg() {
        AhConfig c = new AhConfig();
        c.blocked_components = List.of("gp:item_type");
        c.blocked_item_ids = List.of("minecraft:dirt");
        c.blocked_name_keywords = List.of("scam");
        c.normalize();
        return c;
    }

    /** Ghi component custom lên stack (mô phỏng Pet Key / Point Card). */
    private static ItemStack tag(ItemStack stack, String key, String value) {
        var builder = new net.minecraft.nbt.CompoundTag();
        builder.putString(key, value);
        stack.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(builder));
        return stack;
    }

    @org.junit.jupiter.api.Test void blockedByComponentEvenIfRenamed() {
        AhBlacklist bl = new AhBlacklist(cfg());
        ItemStack key = tag(new ItemStack(Items.TORCH), "gp:item_type", "pet_key");
        key.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Đồ rẻ thôi"));
        AhBlacklist.BlockReason reason = bl.check(key);
        assertNotNull(reason, "Đổi tên KHÔNG được lách qua blacklist component");
        assertTrue(reason.rule().startsWith("component:"));
    }

    @org.junit.jupiter.api.Test void blockedByItemId() {
        AhBlacklist bl = new AhBlacklist(cfg());
        assertNotNull(bl.check(new ItemStack(Items.DIRT)));
        assertNull(bl.check(new ItemStack(Items.DIAMOND)));
    }

    @org.junit.jupiter.api.Test void blockedByNameKeyword() {
        AhBlacklist bl = new AhBlacklist(cfg());
        ItemStack scam = new ItemStack(Items.STICK);
        scam.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("SCAM deal"));
        assertNotNull(bl.check(scam));
    }

    @org.junit.jupiter.api.Test void externalTradeRuleAdapter() {
        AhBlacklist bl = new AhBlacklist(cfg());
        bl.registerRule(new AhBlacklist.TradeRule() {
            @Override public String ruleId() { return "test-mod"; }
            @Override public boolean blocks(ItemStack stack) { return stack.is(Items.EMERALD); }
        });
        assertNotNull(bl.check(new ItemStack(Items.EMERALD)));
        assertNull(bl.check(new ItemStack(Items.IRON_INGOT)));
        bl.unregisterRule("test-mod");
        assertNull(bl.check(new ItemStack(Items.EMERALD)));
    }
}
