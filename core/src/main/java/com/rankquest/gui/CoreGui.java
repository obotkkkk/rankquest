package com.rankquest.gui;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Tien ich mo menu doc-only cho Core (khong phu thuoc module). */
public final class CoreGui {

    private CoreGui() {
    }

    public static CoreMenu open(ServerPlayer player, SimpleContainer container, int rows,
                                Map<Integer, CoreMenu.SlotAction> actions, String title) {
        if (player == null) {
            return null;
        }
        CoreMenu[] holder = new CoreMenu[1];
        UUID owner = player.getUUID();
        Map<Integer, CoreMenu.SlotAction> copy = new HashMap<>(actions);
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> {
                    CoreMenu menu = new CoreMenu(syncId, playerInventory, container, rows, owner, copy);
                    holder[0] = menu;
                    return menu;
                },
                Component.literal(title)));
        return holder[0];
    }

    /** Lap day cac o trong bang pane xam (khong click duoc). */
    public static void fillPanes(SimpleContainer container) {
        ItemStack pane = button(Items.GRAY_STAINED_GLASS_PANE, " ", "§8");
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, pane.copy());
            }
        }
    }

    public static ItemStack button(net.minecraft.world.item.Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal(name).withStyle(style -> style.withItalic(false)));
        java.util.List<Component> lines = new java.util.ArrayList<>();
        for (String line : lore) {
            if (line == null) {
                continue;
            }
            lines.add(Component.literal(line).withStyle(style -> style.withItalic(false)));
        }
        if (!lines.isEmpty()) {
            stack.set(net.minecraft.core.component.DataComponents.LORE,
                    new net.minecraft.world.item.component.ItemLore(lines));
        }
        return stack;
    }

    public static Map<Integer, CoreMenu.SlotAction> actions() {
        return new HashMap<>();
    }

    public static CoreMenu.SlotAction simple(java.util.function.Consumer<ServerPlayer> handler) {
        return (player, button, type) -> {
            if (type == ClickType.PICKUP) {
                handler.accept(player);
            }
        };
    }
}
