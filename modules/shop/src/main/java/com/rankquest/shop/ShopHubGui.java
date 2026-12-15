package com.rankquest.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class ShopHubGui {
    private static final int[] SHOP_SLOTS = {11, 13, 15, 20, 22, 24};

    private ShopHubGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();

        for (int i = 0; i < SHOP_SLOTS.length; i++) {
            int slot = SHOP_SLOTS[i];
            ShopCategory category = ShopModule.registry().atSlot(slot);
            if (i == 0 && category == null) {
                inv.setItem(slot, futureItem());
                actions.put(slot, sp -> sp.sendSystemMessage(Component.literal("§eShop này chưa có gì. §7Sắp ra mắt!")));
            } else if (category == null) {
                inv.setItem(slot, futureItem());
                actions.put(slot, sp -> sp.sendSystemMessage(Component.literal("§eShop này chưa có gì. §7Sắp ra mắt!")));
            } else if (!category.available()) {
                inv.setItem(slot, unavailableItem(category));
                actions.put(slot, sp -> sp.sendSystemMessage(Component.literal("§cShop §f" + category.title() + "§c hiện không khả dụng.")));
            } else {
                inv.setItem(slot, availableItem(category));
                actions.put(slot, category::open);
            }
        }

        inv.setItem(49, item(Items.BOOK, "§6CỬA HÀNG RANKQUEST",
                "§7Chọn 1 trong các cửa hàng"));
        inv.setItem(53, item(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));
        actions.put(53, ServerPlayer::closeContainer);
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new HubMenu(syncId, playerInventory, inv, actions),
                Component.literal("§6§l✦ CỬA HÀNG RANKQUEST ✦")));
    }

    private static ItemStack availableItem(ShopCategory category) {
        return item(iconFor(category.icon()), "§a§l" + category.title(), lore(category.lore()));
    }

    private static ItemStack unavailableItem(ShopCategory category) {
        return item(Items.GRAY_DYE, "§8§l" + category.title(), "§cShop hiện không khả dụng",
                "§7Module liên quan chưa được bật");
    }

    private static ItemStack futureItem() {
        return item(Items.GRAY_STAINED_GLASS_PANE, "§8§lSắp ra mắt", "§7Chỗ dành cho shop mới");
    }

    private static Item iconFor(String icon) {
        if ("NETHER_STAR".equals(icon)) {
            return Items.NETHER_STAR;
        }
        if ("DIAMOND".equals(icon)) {
            return Items.DIAMOND;
        }
        return Items.CHEST;
    }

    private static String[] lore(List<String> lore) {
        return lore == null ? new String[0] : lore.toArray(String[]::new);
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new java.util.ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    private static final class HubMenu extends ChestMenu {
        private final Map<Integer, Consumer<ServerPlayer>> actions;

        HubMenu(int syncId, net.minecraft.world.entity.player.Inventory playerInventory,
                net.minecraft.world.Container container, Map<Integer, Consumer<ServerPlayer>> actions) {
            super(MenuType.GENERIC_9x6, syncId, playerInventory, container, 6);
            this.actions = actions;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType,
                            net.minecraft.world.entity.player.Player player) {
            if (player instanceof ServerPlayer serverPlayer) {
                Consumer<ServerPlayer> action = actions.get(slotId);
                if (action != null) {
                    action.accept(serverPlayer);
                }
            }
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }
    }
}
