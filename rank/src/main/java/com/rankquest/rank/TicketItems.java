package com.rankquest.rank;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Ve tao rank = vat pham that trong tui (giay co ten + lore + the NBT "rq_ticket").
 * Chuot phai vao ve -> chat hoi ten rank -> go ten hoac "huy".
 */
public final class TicketItems {

    public static final String TAG = "rq_ticket";

    private TicketItems() {
    }

    public static ItemStack of(TicketDef def) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.literal("§" + def.color() + "§l✉ " + def.name() + " §8[" + def.shortName() + "]"));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7Tạo được §f1 §7rank riêng của bạn"));
        lore.add(Component.literal("§8• §7Slot nhiệm vụ: §e+" + def.questSlots()));
        lore.add(Component.literal("§8• §7Lượt huỷ/ngày: §e+" + def.cancelPerDay()));
        lore.add(Component.literal("§8• §7Thưởng Point: §e+" + def.rewardBonusPct() + "%"));
        lore.add(Component.literal("§8• §7Tên tối đa: §e" + def.maxNameLen() + " ký tự"));
        lore.add(Component.literal(""));
        lore.add(Component.literal("§aChuột phải để nhập tên rank"));
        lore.add(Component.literal("§8Gõ §chuy§8 để huỷ và giữ vé"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG, def.id());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    /** Doc ticket id trong item, null neu khong phai ve. */
    public static String ticketId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(TAG)) {
            return null;
        }
        String id = tag.getString(TAG).orElse("");
        return id.isEmpty() ? null : id;
    }
}
