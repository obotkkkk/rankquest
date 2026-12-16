package com.rankquest.customshop;

import com.rankquest.shop.ShopHubGui;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** GUI ví dụ của module customshop (server-side, không cần client mod). */
public final class CustomShopGui {
    private static final int SIZE = 27;

    private CustomShopGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(SIZE);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();

        container.setItem(11, item(Items.DIAMOND, "§b§lKim cương ví dụ",
                "§7Vật phẩm minh họa của module customshop",
                "§8Không phải giao dịch thật"));
        container.setItem(13, item(Items.EMERALD, "§a§lShop vật phẩm",
                "§7GUI do module customshop tự mở",
                "§7rankquest-shop không cần biết code bên trong"));
        container.setItem(15, item(Items.ARROW, "§e« Quay lại Shop Hub",
                "§7Mở lại /shopgui"));
        container.setItem(22, item(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));

        actions.put(15, ShopHubGui::open);
        actions.put(22, ServerPlayer::closeContainer);

        UUID owner = player.getUUID();
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) ->
                        new CustomMenu(syncId, playerInventory, container, actions, owner),
                Component.literal("§a§lSHOP VẬT PHẨM §8- §7customshop")));
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        List<Component> lines = new java.util.ArrayList<>();
        for (String line : lore) {
            lines.add(Component.literal(line));
        }
        stack.set(DataComponents.LORE, new ItemLore(lines));
        return stack;
    }

    private static final class CustomMenu extends ChestMenu {
        private final Map<Integer, Consumer<ServerPlayer>> actions;
        private final UUID owner;
        private boolean closed;

        CustomMenu(int syncId, Inventory playerInventory, SimpleContainer container,
                   Map<Integer, Consumer<ServerPlayer>> actions, UUID owner) {
            super(MenuType.GENERIC_9x3, syncId, playerInventory, container, 3);
            this.actions = actions;
            this.owner = owner;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (closed || !(player instanceof ServerPlayer sp) || !owner.equals(sp.getUUID())) {
                return;
            }
            Consumer<ServerPlayer> action = actions.get(slotId);
            if (action != null) {
                action.accept(sp);
            }
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
            return false;
        }

        @Override
        public boolean canDragTo(Slot slot) {
            return false;
        }

        @Override
        public void removed(Player player) {
            closed = true;
            super.removed(player);
        }
    }
}
