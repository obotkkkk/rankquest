package com.rankquest.veso;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Ve so la vat pham that trong tui: Paper co ten + lore + CustomData "rq_veso_ticket".
 *
 * <p>Ticket id nam trong CustomData nen khong the sua bang cach doi ten item; moi ve co
 * {@code max_stack_size = 1} de khong bao gio bi gop chung stack.</p>
 */
public final class VesoItemFactory {

    public static final String TAG = "rq_veso_ticket";

    private VesoItemFactory() {
    }

    public static ItemStack create(String ticketId, String day) {
        VesoConfig.Messages msg = VesoConfig.get().messages;
        ItemStack stack = new ItemStack(Items.PAPER);
        String shortId = ticketId == null ? "?" : ticketId.substring(Math.max(0, ticketId.length() - 6));
        stack.set(DataComponents.CUSTOM_NAME,
                Component.literal("§d§l✉ VÉ SỐ §8#" + shortId));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(fill(msg.ticket_lore_date, "day", day)));
        lore.add(Component.literal(fill(msg.ticket_lore_expiry, "day", day)));
        lore.add(Component.literal("§8§m                       "));
        lore.add(Component.literal("§7Có §e7 §7ô ẩn, đối chiếu với §e7 §7mục tiêu trong ngày."));
        lore.add(Component.literal("§aChuột phải để mở bảng cào vé"));
        lore.add(Component.literal("§8Mã vé: §7" + (ticketId == null ? "?" : ticketId)));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.MAX_STACK_SIZE, 1);
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG, ticketId == null ? "" : ticketId);
        tag.putString("rq_veso_day", day == null ? "" : day);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    /** Ticket id trong item, null neu khong phai ve so cua module. */
    public static String ticketId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        String id = tag.getString(TAG).orElse("");
        return id.isEmpty() ? null : id;
    }

    /** Tra ve true neu item da bi xoa khoi tui. */
    public static boolean removeFromInventory(ServerPlayer player, String ticketId) {
        if (player == null || ticketId == null) {
            return false;
        }
        var inventory = player.getInventory();
        boolean removed = false;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (ticketId.equals(ticketId(stack))) {
                inventory.setItem(slot, ItemStack.EMPTY);
                removed = true;
            }
        }
        if (removed) {
            inventory.setChanged();
        }
        return removed;
    }

    /**
     * Dua ve vao tui; tui day thi tha duoi chan nguoi choi de khong mat ve.
     * Tra ve true neu vao tui, false neu phai tha ra dat.
     */
    public static boolean give(ServerPlayer player, ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return false;
        }
        if (player.getInventory().add(stack)) {
            player.getInventory().setChanged();
            return true;
        }
        player.drop(stack, false);
        return false;
    }

    public static String fill(String template, String key, String value) {
        if (template == null) {
            return "";
        }
        return template.replace("{" + key + "}", value == null ? "" : value);
    }
}
