package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.economy.EconomyManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class SellCommands {
    private SellCommands() {}

    public static void sellHeld(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cHãy cầm vật phẩm cần bán trên tay."));
            return;
        }
        if (isShulker(held)) {
            sellShulker(player, held);
            return;
        }
        String id = registryId(held);
        BigDecimal unitPrice = ShopModule.sellConfig().priceFor(id);
        if (unitPrice == null || unitPrice.signum() <= 0) {
            player.sendSystemMessage(Component.literal("§cVật phẩm này không có giá bán."));
            return;
        }
        int count = held.getCount();
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(count));
        EconomyManager.DecimalResult result = credit(player, total, "shop.sell.hand:" + player.getUUID() + ":" + System.nanoTime());
        if (!result.ok()) {
            player.sendSystemMessage(Component.literal("§cGiao dịch thất bại, vật phẩm không bị mất."));
            return;
        }
        held.shrink(count);
        player.sendSystemMessage(Component.literal("§aĐã bán §e" + count + " " + id
                + "§a được §e" + com.rankquest.util.PointAmount.format(total) + " Point"));
    }

    public static void sellShulker(ServerPlayer player, ItemStack shulker) {
        ItemContainerContents container = shulker.get(DataComponents.CONTAINER);
        if (container == null) {
            player.sendSystemMessage(Component.literal("§cShulker box này trống."));
            return;
        }
        List<ItemStack> remaining = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int sold = 0;
        for (ItemStack inner : container.nonEmptyItemsCopy()) {
            BigDecimal price = ShopModule.sellConfig().priceFor(registryId(inner));
            if (price != null && price.signum() > 0) {
                sold += inner.getCount();
                total = total.add(price.multiply(BigDecimal.valueOf(inner.getCount())));
            } else {
                remaining.add(inner.copy());
            }
        }
        if (sold == 0) {
            player.sendSystemMessage(Component.literal("§cShulker box không chứa vật phẩm có giá bán."));
            return;
        }
        EconomyManager.DecimalResult result = credit(player, total,
                "shop.sell.shulker:" + player.getUUID() + ":" + System.nanoTime());
        if (!result.ok()) {
            player.sendSystemMessage(Component.literal("§cGiao dịch thất bại, shulker và nội dung không bị thay đổi."));
            return;
        }
        if (remaining.isEmpty()) {
            shulker.shrink(1);
        } else {
            shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(remaining));
        }
        player.sendSystemMessage(Component.literal("§aĐã bán §e" + sold
                + "§a vật phẩm trong shulker được §e"
                + com.rankquest.util.PointAmount.format(total) + " Point"));
    }

    public static EconomyManager.DecimalResult credit(ServerPlayer player, BigDecimal amount, String key) {
        return RankQuestAPI.economy().addDecimalSync(player.getName().getString(), amount,
                "shop.sell.normal", key, "player");
    }

    public static String registryId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    public static boolean isShulker(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String id = registryId(stack);
        return id.endsWith("shulker_box");
    }

    public static void returnOrDrop(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        boolean added = player.getInventory().add(stack.copy());
        if (!added) player.drop(stack.copy(), false);
    }
}
