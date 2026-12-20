package com.rankquest.vipshop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Sinh ItemStack cho sản phẩm Shop VIP.
 *
 * <p>Item đặc biệt {@code pet_name_card} (Thẻ Đổi Tên Pet) được dựng TRỰC TIẾP tại đây
 * với cùng định danh custom_data mà module gachapet nhận diện
 * ({@code gp:item_type = gachapet:pet_name_card}) - hai module KHÔNG phụ thuộc code
 * nhau, chỉ thống nhất chuỗi định danh. Đổi tên/sửa lore trên item KHÔNG xoá được
 * component nên không giả mạo được.</p>
 */
public final class VipShopItems {

    /** Phải trùng GpItems.TAG_TYPE của module gachapet. */
    static final String TAG_TYPE = "gp:item_type";
    /** Phải trùng GpItems.TYPE_PET_NAME_CARD của module gachapet. */
    static final String TYPE_PET_NAME_CARD = "gachapet:pet_name_card";
    /** Phải trùng GpItems.TAG_CARD_NAME của module gachapet. */
    static final String TAG_CARD_NAME = "gp:card_name";

    private VipShopItems() {
    }

    /** ItemStack hiển thị trong GUI (icon sản phẩm). */
    public static ItemStack displayIcon(VipShopConfig.VipItem item) {
        return build(item, true);
    }

    /** ItemStack trao cho người chơi khi mua (thẻ đổi tên khởi tạo chưa nhập tên). */
    public static ItemStack deliverItem(VipShopConfig.VipItem item) {
        return build(item, false);
    }

    private static ItemStack build(VipShopConfig.VipItem item, boolean forGui) {
        if ("pet_name_card".equals(item.specialItem)) {
            return petNameCard(item);
        }
        Item vanilla = itemOf(item.item, Items.PAPER);
        ItemStack stack = new ItemStack(vanilla, 1);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(color(item.displayName))
                .withStyle(s -> s.withItalic(false)));
        if (!item.lore.isEmpty()) {
            List<Component> lore = new ArrayList<>();
            for (String line : item.lore) {
                lore.add(Component.literal(color(line)));
            }
            stack.set(DataComponents.LORE, new ItemLore(lore));
        }
        return stack;
    }

    /** Thẻ đổi tên Pet - cùng định danh custom_data với module gachapet. */
    private static ItemStack petNameCard(VipShopConfig.VipItem item) {
        ItemStack stack = new ItemStack(itemOf(item.item, Items.NAME_TAG), 1);
        String name = item.displayName == null ? "§6§lThẻ Đổi Tên Pet" : color(item.displayName);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name)
                .withStyle(s -> s.withItalic(false)));
        List<Component> lore = new ArrayList<>();
        for (String line : item.lore) {
            lore.add(Component.literal(color(line)));
        }
        lore.add(Component.literal("§8Tiêu 1 thẻ mỗi lần đổi tên pet"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, TYPE_PET_NAME_CARD);
        tag.putString(TAG_CARD_NAME, ""); // chưa nhập tên
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static Item itemOf(String id, Item fallback) {
        try {
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(id.trim()));
            return item == null ? fallback : item;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** &-mã màu + hex &#RRGGBB -> § (server-side hiển thị trực tiếp). */
    public static String color(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '&') {
                if (i + 7 < raw.length() && raw.charAt(i + 1) == '#') {
                    boolean hex = true;
                    for (int j = 2; j <= 7; j++) {
                        char h = raw.charAt(i + j);
                        if (!((h >= '0' && h <= '9') || (h >= 'a' && h <= 'f')
                                || (h >= 'A' && h <= 'F'))) {
                            hex = false;
                            break;
                        }
                    }
                    if (hex) {
                        sb.append('§').append('x');
                        for (int j = 2; j <= 7; j++) {
                            sb.append('§').append(Character.toLowerCase(raw.charAt(i + j)));
                        }
                        i += 7;
                        continue;
                    }
                }
                char next = i + 1 < raw.length() ? Character.toLowerCase(raw.charAt(i + 1)) : '?';
                if ("0123456789abcdefklmnor".indexOf(next) >= 0) {
                    sb.append('§').append(next);
                    i++;
                    continue;
                }
                sb.append(c);
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }
}
