package com.rankquest.gachapet;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * Pet Key & Thẻ Point: dùng **vanilla item + custom data component** (server-side mod,
 * client vanilla không thấy custom item type).
 *
 * <p>Chống gian lận: định danh nằm trong CUSTOM_DATA component — đổi tên/sửa lore
 * KHÔNG xoá được component; Auction House của server cũng chặn bán theo component này.</p>
 */
public final class GpItems {

    private GpItems() {
    }

    // ===== Keys trong CUSTOM_DATA =====
    public static final String TAG_TYPE = "gp:item_type";
    public static final String TYPE_PET_KEY = "gachapet:key";
    public static final String TYPE_POINT_CARD = "gachapet:point_card";
    /** v3: Thẻ đổi tên Pet (Shop VIP bán - dùng Shift+chuột phải lên pet của mình). */
    public static final String TYPE_PET_NAME_CARD = "gachapet:pet_name_card";
    public static final String TAG_RARITY = "gp:rarity";
    public static final String TAG_TOKEN = "gp:key_token";
    /** Key Set: gộp nhiều key cùng bậc thành 1 item; mở lần nào cũng tiêu 1 key, random như thường. */
    public static final String TYPE_KEY_SET = "gachapet:key_set";
    public static final String TAG_SET_COUNT = "gp:set_count";
    public static final String TAG_POINTS = "gp:points";
    /** v3: tên đã nhập trên thẻ (rỗng = chưa nhập - chưa tiêu thẻ). */
    public static final String TAG_CARD_NAME = "gp:card_name";

    private static final Identifier KEY_ITEM_ID = Identifier.parse("minecraft:nether_star");
    private static final Identifier CARD_ITEM_ID = Identifier.parse("minecraft:paper");

    // ================= Pet Key =================

    public static ItemStack petKey(GpPetRarity rarity) {
        ItemStack stack = new ItemStack(itemOf(KEY_ITEM_ID, Items.NETHER_STAR));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§e🔑 " + GachaEngine.keyLabel(rarity))
                .withStyle(s -> s.withItalic(false)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7– Bậc: " + rarity.color() + rarity.displayName() + " §7(" + rarity.name() + ")"));
        lore.add(Component.literal("§7– Chuột phải để mở GUI quay pet"));
        lore.add(Component.literal("§7– Key bậc nào chỉ mở pet §fcùng bậc"));
        lore.add(Component.literal("§8Soulbound – không bán/giao dịch được"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, TYPE_PET_KEY);
        tag.putString(TAG_RARITY, rarity.name());
        tag.putString(TAG_TOKEN, GachaEngine.newKeyToken());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    // ================= Thẻ Point =================

    public static ItemStack pointCard(long points) {
        ItemStack stack = new ItemStack(itemOf(CARD_ITEM_ID, Items.PAPER));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§b💎 Thẻ Point §f(" + points + ")")
                .withStyle(s -> s.withItalic(false)));
        long tax = GachaEngine.pointCardTax(GpState.config(), points);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7– Chuột phải để nhận §e" + points + " Point"));
        if (tax > 0) {
            lore.add(Component.literal("§7– Trừ thuế TNCN §e" + tax + " §7→ thực nhận §a" + (points - tax)));
        }
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, TYPE_POINT_CARD);
        tag.putLong(TAG_POINTS, points);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    // ================= Thẻ đổi tên Pet (v3) =================

    /** Thẻ đổi tên Pet - danh tính nằm trong CUSTOM_DATA nên không giả mạo được. */
    public static ItemStack petNameCard() {
        ItemStack stack = new ItemStack(itemOf(Identifier.parse("minecraft:name_tag"), Items.NAME_TAG));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§6§lThẻ Đổi Tên Pet")
                .withStyle(s -> s.withItalic(false)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7– Chuột phải: nhập tên muốn đặt"));
        lore.add(Component.literal("§7– Chuột phải lần nữa: đổi tên khác trên thẻ"));
        lore.add(Component.literal("§e– Shift + chuột phải vào Pet của bạn để đổi tên"));
        lore.add(Component.literal("§7– Hỗ trợ mã màu &a &b &c &6, hex &#FFAA00, icon ♥ ★"));
        lore.add(Component.literal("§8Tiêu 1 thẻ mỗi lần đổi tên pet"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, TYPE_PET_NAME_CARD);
        tag.putString(TAG_CARD_NAME, "");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    public static boolean isPetNameCard(ItemStack stack) {
        return tagType(stack).equals(TYPE_PET_NAME_CARD);
    }

    /** Tên đã nhập trên thẻ (null nếu không phải thẻ; "" = chưa nhập). */
    public static String cardTypedName(ItemStack stack) {
        CustomData data = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        return tag.contains(TAG_CARD_NAME) ? tag.getString(TAG_CARD_NAME).orElse("") : null;
    }

    /** Ghi tên đã nhập lên thẻ (chỉ sửa tên trên thẻ - CHƯA tiêu thẻ). */
    public static void setCardTypedName(ItemStack stack, String name) {
        if (stack == null) {
            return;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        tag.putString(TAG_TYPE, TYPE_PET_NAME_CARD);
        tag.putString(TAG_CARD_NAME, name == null ? "" : name);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        boolean hasName = name != null && !name.isBlank();
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(hasName
                ? "§6§lThẻ Đổi Tên Pet §f→ " + name
                : "§6§lThẻ Đổi Tên Pet").withStyle(s -> s.withItalic(false)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(hasName
                ? "§7Tên sẽ áp: " + name
                : "§7– Chuột phải: nhập tên muốn đặt"));
        lore.add(Component.literal("§7– Chuột phải lần nữa: đổi tên khác trên thẻ"));
        lore.add(Component.literal("§e– Shift + chuột phải vào Pet của bạn để đổi tên"));
        lore.add(Component.literal("§8Tiêu 1 thẻ mỗi lần đổi tên pet"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
    }

    // ================= Nhận diện =================

    public static boolean isPetKey(ItemStack stack) {
        return tagType(stack).equals(TYPE_PET_KEY);
    }

    public static boolean isPointCard(ItemStack stack) {
        return tagType(stack).equals(TYPE_POINT_CARD);
    }

    public static String tagType(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return "";
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return "";
        }
        String value = data.copyTag().getString(TAG_TYPE).orElse("");
        return value == null ? "" : value;
    }

    public static GpPetRarity keyRarity(ItemStack stack) {
        if (!isPetKey(stack)) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        String rarity = data.copyTag().getString(TAG_RARITY).orElse("");
        return GpPetRarity.parse(rarity);
    }

    // ================= Key Set (gộp key) =================

    /** Tạo Key Set: 1 item đựng {@code count} key cùng bậc. */
    public static ItemStack petKeySet(GpPetRarity rarity, int count) {
        ItemStack stack = new ItemStack(itemOf(KEY_ITEM_ID, Items.NETHER_STAR));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§e🔑 Key Set §f" + rarity.displayName()
                + " §7×" + count).withStyle(s -> s.withItalic(false)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7– Bậc: " + rarity.color() + rarity.displayName()));
        lore.add(Component.literal("§7– Chuột phải: mở §f1 key§7 trong set (random như thường)"));
        lore.add(Component.literal("§7– §eShift + chuột phải: mở §fTOÀN BỘ §erồi tổng hợp kết quả"));
        lore.add(Component.literal("§8Gộp từ các Key cùng bậc trong GUI quay pet"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag tag = new CompoundTag();
        tag.putString(TAG_TYPE, TYPE_KEY_SET);
        tag.putString(TAG_RARITY, rarity.name());
        tag.putInt(TAG_SET_COUNT, Math.max(1, count));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    public static boolean isKeySet(ItemStack stack) {
        return tagType(stack).equals(TYPE_KEY_SET);
    }

    public static GpPetRarity keySetRarity(ItemStack stack) {
        if (!isKeySet(stack)) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        String rarity = data.copyTag().getString(TAG_RARITY).orElse("");
        return GpPetRarity.parse(rarity);
    }

    public static int keySetCount(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0;
        }
        return data.copyTag().getInt(TAG_SET_COUNT).orElse(0);
    }

    /** Trừ 1 key trong set (đúng số n còn lại, KHÔNG đụng count 64 của ItemStack).
     *  Còn 0 -> xoá item. Trả về số key còn lại sau khi trừ. */
    public static int keySetConsumeOne(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            stack.setCount(0);
            return 0;
        }
        int remaining = data.copyTag().getInt(TAG_SET_COUNT).orElse(0) - 1;
        CompoundTag tag = data.copyTag();
        if (remaining <= 0) {
            stack.setCount(0); // hết set -> xoá item
            return 0;
        }
        tag.putInt(TAG_SET_COUNT, remaining);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§e🔑 Key Set §f" + rarityNameOf(tag)
                + " §7×" + remaining).withStyle(s -> s.withItalic(false)));
        return remaining;
    }

    private static String rarityNameOf(CompoundTag tag) {
        return GpPetRarity.parse(tag.getString(TAG_RARITY).orElse("")).displayName();
    }

    public static long cardPoints(ItemStack stack) {
        if (!isPointCard(stack)) {
            return 0;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return 0;
        }
        return data.copyTag().getLong(TAG_POINTS).orElse(0L);
    }

    private static Item itemOf(Identifier id, Item fallback) {
        Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
        return item == null ? fallback : item;
    }

    // ================= GUI helpers =================

    public static ItemStack button(Item item, String name, String... lore) {
        return button(item, name, List.of(lore));
    }

    public static ItemStack button(Item item, String name, List<String> loreLines) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name)
                .withStyle(s -> s.withItalic(false)));
        if (loreLines != null && !loreLines.isEmpty()) {
            List<Component> lines = new ArrayList<>();
            for (String line : loreLines) {
                if (line == null) {
                    continue;
                }
                lines.add(Component.literal(line).withStyle(s -> s.withItalic(false)));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    /** Ghi lore lên stack có sẵn (giữ CUSTOM_NAME + components đã set). */
    public static ItemStack buttonWithLore(ItemStack stack, List<String> loreLines) {
        if (loreLines != null && !loreLines.isEmpty()) {
            List<Component> lines = new ArrayList<>();
            for (String line : loreLines) {
                if (line == null) {
                    continue;
                }
                lines.add(Component.literal(line).withStyle(s -> s.withItalic(false)));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    public static ItemStack pane() {
        return button(Items.GRAY_STAINED_GLASS_PANE, " ");
    }

    public static ItemStack greenPane() {
        return button(Items.LIME_STAINED_GLASS_PANE, " ");
    }
}
