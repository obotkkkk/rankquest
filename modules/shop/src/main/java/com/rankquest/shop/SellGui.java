package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.economy.EconomyManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.MenuProvider;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.ItemContainerContents;
import java.util.ArrayList;
import java.util.List;

import java.math.BigDecimal;

public final class SellGui {
    private SellGui() {}

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(27);
        container.setItem(26, new ItemStack(Items.EMERALD));
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, playerInventory, p) -> new SellMenu(syncId, playerInventory, container, player),
                Component.literal("§2§lBán vật phẩm")));
    }

    private static final class SellMenu extends ChestMenu {
        private final SimpleContainer container;
        private final ServerPlayer owner;

        SellMenu(int syncId, Inventory playerInventory, SimpleContainer container, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, syncId, playerInventory, container, 3);
            this.container = container;
            this.owner = owner;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, net.minecraft.world.entity.player.Player player) {
            if (slotId == 26 && player instanceof ServerPlayer sp) {
                sell(sp);
                return;
            }
            super.clicked(slotId, button, clickType, player);
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            if (index >= 27) return super.quickMoveStack(player, index);
            return ItemStack.EMPTY;
        }

        private void sell(ServerPlayer player) {
            BigDecimal total = BigDecimal.ZERO;
            int sold = 0;
            for (int slot = 0; slot < 26; slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) continue;
                if (SellCommands.isShulker(stack)) {
                    ItemContainerContents innerContainer = stack.get(DataComponents.CONTAINER);
                    if (innerContainer == null) continue;
                    for (ItemStack inner : innerContainer.nonEmptyItemsCopy()) {
                        BigDecimal price = ShopModule.sellConfig().priceFor(SellCommands.registryId(inner));
                        if (price != null && price.signum() > 0) {
                            sold += inner.getCount();
                            total = total.add(price.multiply(BigDecimal.valueOf(inner.getCount())));
                        }
                    }
                    continue;
                }
                BigDecimal price = ShopModule.sellConfig().priceFor(SellCommands.registryId(stack));
                if (price != null && price.signum() > 0) {
                    sold += stack.getCount();
                    total = total.add(price.multiply(BigDecimal.valueOf(stack.getCount())));
                }
            }
            if (sold == 0) {
                player.sendSystemMessage(Component.literal("§cKhông có vật phẩm có giá trong giao diện."));
                return;
            }
            EconomyManager.DecimalResult result = SellCommands.credit(player, total,
                    "shop.sell.gui:" + player.getUUID() + ":" + System.nanoTime());
            if (!result.ok()) {
                player.sendSystemMessage(Component.literal("§cGiao dịch thất bại, vật phẩm chưa bị thay đổi."));
                return;
            }
            for (int slot = 0; slot < 26; slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) continue;
                if (SellCommands.isShulker(stack)) {
                    ItemContainerContents innerContainer = stack.get(DataComponents.CONTAINER);
                    if (innerContainer != null) {
                        List<ItemStack> remaining = new ArrayList<>();
                        int shulkerSold = 0;
                        for (ItemStack inner : innerContainer.nonEmptyItemsCopy()) {
                            BigDecimal price = ShopModule.sellConfig().priceFor(SellCommands.registryId(inner));
                            if (price != null && price.signum() > 0) {
                                shulkerSold += inner.getCount();
                            } else {
                                remaining.add(inner.copy());
                            }
                        }
                        if (shulkerSold > 0) {
                            if (remaining.isEmpty()) {
                                container.setItem(slot, ItemStack.EMPTY);
                            } else {
                                stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(remaining));
                            }
                        }
                    }
                    continue;
                }
                BigDecimal price = ShopModule.sellConfig().priceFor(SellCommands.registryId(stack));
                if (price != null && price.signum() > 0) {
                    container.setItem(slot, ItemStack.EMPTY);
                } else {
                    SellCommands.returnOrDrop(player, stack.copy());
                    container.setItem(slot, ItemStack.EMPTY);
                }
            }
            container.setChanged();
            player.sendSystemMessage(Component.literal("§aĐã bán §e" + sold
                    + "§a vật phẩm được §e" + com.rankquest.util.PointAmount.format(total) + " Point"));
        }
    }
}
