package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SellCommands {
    private static final Set<UUID> SELL_LOCKS = ConcurrentHashMap.newKeySet();

    private SellCommands() {}

    public static boolean beginSale(ServerPlayer player) {
        return player != null && SELL_LOCKS.add(player.getUUID());
    }

    public static void endSale(ServerPlayer player) {
        if (player != null) {
            SELL_LOCKS.remove(player.getUUID());
        }
    }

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
        if (!beginSale(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        try {
            int count = held.getCount();
            BigDecimal total = PointAmount.normalize(unitPrice.multiply(BigDecimal.valueOf(count)));
            EconomyManager.DecimalResult result = creditWithReason(player, total,
                    "shop.sell.hand", "shop.sell.hand:" + player.getUUID() + ":" + System.nanoTime());
            if (!result.ok()) {
                player.sendSystemMessage(Component.literal("§cGiao dịch thất bại, vật phẩm không bị mất."));
                return;
            }
            held.shrink(count);
            player.sendSystemMessage(Component.literal("§aĐã bán §e" + count + " " + id
                    + "§a được §e" + PointAmount.format(total) + " Point"));
        } finally {
            endSale(player);
        }
    }

    /**
     * Bán phần nội dung có giá trong Shulker Box đang cầm.
     * Shulker Box không bao giờ bị bán/xóa; nội dung không bán được được giữ nguyên.
     */
    public static void sellShulker(ServerPlayer player, ItemStack shulker) {
        if (!beginSale(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        try {
            ShulkerSellEngine engine = new ShulkerSellEngine(ShopModule.sellConfig());
            ShulkerSellEngine.Plan plan = engine.plan(shulker);
            if (!plan.valid()) {
                player.sendSystemMessage(Component.literal("§c" + plan.error()));
                return;
            }
            if (!plan.hasSale()) {
                player.sendSystemMessage(Component.literal("§cShulker box không chứa vật phẩm có giá bán."));
                return;
            }
            EconomyManager.DecimalResult result = creditWithReason(player,
                    plan.total(), "shop.sell.shulker",
                    "shop.sell.shulker:" + player.getUUID() + ":" + System.nanoTime());
            if (!result.ok()) {
                player.sendSystemMessage(Component.literal(
                        "§cGiao dịch thất bại, shulker và nội dung không bị thay đổi."));
                return;
            }
            // Chỉ ghi đè Data Components sau khi giao dịch Point đã commit thành công.
            replaceItemData(shulker, plan.updatedShulker());
            player.getInventory().setChanged();
            player.sendSystemMessage(Component.literal("§aĐã bán §e" + plan.soldCount()
                    + "§a vật phẩm trong shulker được §e"
                    + PointAmount.format(plan.total()) + " Point"));
        } finally {
            endSale(player);
        }
    }

    /** Ghi nội dung đã cập nhật vào đúng ItemStack đang nằm trong inventory/GUI. */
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

    public static EconomyManager.DecimalResult credit(ServerPlayer player, BigDecimal amount, String key) {
        return creditWithReason(player, amount, "shop.sell.normal", key);
    }

    public static EconomyManager.DecimalResult creditWithReason(ServerPlayer player, BigDecimal amount,
                                                                 String reason, String key) {
        return RankQuestAPI.economy().addDecimalSync(player.getName().getString(), amount,
                reason, key, "player");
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
        ItemStack copy = stack.copy();
        boolean added = player.getInventory().add(copy);
        if (!added) {
            player.drop(copy, false);
        }
    }
}
