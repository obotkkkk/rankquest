package com.rankquest.economyshop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Tiện ích dựng item/nút và mở menu shop. */
public final class ShopGuiUtil {
    private ShopGuiUtil() {
    }

    public static ItemStack button(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    public static ItemStack withLore(ItemStack base, String name, List<String> lore) {
        ItemStack stack = base.copy();
        if (name != null) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        }
        if (lore != null && !lore.isEmpty()) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    public static void fillBorder(SimpleContainer inv) {
        ItemStack dark = button(Items.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack light = button(Items.BLACK_STAINED_GLASS_PANE, " ");
        int size = inv.getContainerSize();
        for (int slot = 0; slot < size; slot++) {
            int col = slot % 9;
            int row = slot / 9;
            boolean border = row == 0 || row == (size / 9) - 1 || col == 0 || col == 8;
            if (border) {
                inv.setItem(slot, slot % 2 == 0 ? dark : light);
            }
        }
    }

    public static void fillPanes(SimpleContainer inv) {
        ItemStack pane = button(Items.GRAY_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            if (inv.getItem(slot).isEmpty()) {
                inv.setItem(slot, pane.copy());
            }
        }
    }

    public static ShopMenu open(ServerPlayer player, SimpleContainer container, int rows,
                                Map<Integer, ShopMenu.SlotAction> actions, String title) {
        ShopMenu[] holder = new ShopMenu[1];
        UUID owner = player.getUUID();
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> {
                    ShopMenu menu = new ShopMenu(syncId, playerInventory, container, rows, owner, actions);
                    holder[0] = menu;
                    return menu;
                },
                Component.literal(title)));
        return holder[0];
    }

    public static String prettyId(String id) {
        int colon = id.indexOf(':');
        String path = colon >= 0 ? id.substring(colon + 1) : id;
        return path.replace('_', ' ');
    }

    public static String roman(int level) {
        return switch (level) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(level);
        };
    }
}
