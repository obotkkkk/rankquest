package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.math.BigDecimal;
import java.util.List;

/** Tiện ích dùng chung cho bán vật phẩm. */
public final class SellSupport {
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private SellSupport() {
    }

    public static String registryId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static boolean isShulker(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return registryId(stack).endsWith("shulker_box");
    }

    public static void replaceItemData(ItemStack target, ItemStack updated) {
        if (target == null || target.isEmpty() || updated == null || updated.isEmpty()) {
            return;
        }
        ItemContainerContents contents = updated.get(DataComponents.CONTAINER);
        if (contents == null) {
            target.remove(DataComponents.CONTAINER);
        } else {
            target.set(DataComponents.CONTAINER, contents);
        }
    }

    public static boolean isSellableClean(EconomyShopConfig config, ItemStack stack) {
        BigDecimal price = config.sellPriceForClean(stack);
        return price != null && price.signum() > 0;
    }

    public static boolean isOnline(ServerPlayer player) {
        if (player == null || player.hasDisconnected() || player.isRemoved()) {
            return false;
        }
        var server = RankQuestAPI.server();
        if (server == null) {
            return false;
        }
        return server.getPlayerList().getPlayerByName(player.getName().getString()) == player;
    }

    public static void returnBuffer(ServerPlayer player, List<ItemStack> buffer) {
        for (ItemStack stack : buffer) {
            if (stack == null || stack.isEmpty()) continue;
            returnOrDrop(player, stack.copy());
        }
    }

    public static void returnOrDrop(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        if (player != null && isOnline(player) && player.getInventory().add(stack)) {
            return;
        }
        try {
            if (player != null) {
                player.drop(stack, false);
            }
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] KHÔNG trả được vật phẩm {} cho {}: {}",
                    stack.getItem(), player != null ? player.getName().getString() : "?", t.toString());
        }
    }
}
