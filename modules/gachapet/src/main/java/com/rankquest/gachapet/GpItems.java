package com.rankquest.gachapet;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Custom items của gachapet: Pet Key + Point Card. */
public final class GpItems {

    private GpItems() {}

    /** Pane xám (gray stained glass pane) không click được. */
    public static ItemStack pane() {
        return button(Items.GRAY_STAINED_GLASS_PANE, " ", "§8");
    }

    /** Button có tên + lore, dùng cho GUI. */
    public static ItemStack buttonWithLore(Item item, String name, List<String> titles,
                                            List<String> lores) {
        ItemStack stack = new ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal(name)
                        .withStyle(s -> s.withItalic(false)));
        java.util.List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
        if (titles != null) for (String t : titles)
            lines.add(net.minecraft.network.chat.Component.literal(t).withStyle(s -> s.withItalic(false)));
        if (lores != null) for (String l : lores)
            lines.add(net.minecraft.network.chat.Component.literal(l).withStyle(s -> s.withItalic(false)));
        if (!lines.isEmpty()) {
            stack.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines));
        }
        return stack;
    }

    /** Button đơn giản từ CoreGui (copy vì không phải package same). */
    public static ItemStack button(Item item, String name, String... loreLines) {
        ItemStack stack = new ItemStack(item);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal(name).withStyle(s -> s.withItalic(false)));
        java.util.List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
        for (String line : loreLines) {
            if (line == null) continue;
            lines.add(net.minecraft.network.chat.Component.literal(line).withStyle(s -> s.withItalic(false)));
        }
        if (!lines.isEmpty()) {
            stack.set(net.minecraft.core.component.DataComponents.LORE,
                    new net.minecraft.world.item.component.ItemLore(lines));
        }
        return stack;
    }

    /** ResourceLocation cho item type (dùng để đăng ký với BuiltInRegistries). */
    public static final ResourceLocation PET_KEY_LOC = ResourceLocation.fromNamespaceAndPath(
            GachaPet.MOD_ID, GachaPet.ITEM_PET_KEY);
    public static final ResourceLocation POINT_CARD_LOC = ResourceLocation.fromNamespaceAndPath(
            GachaPet.MOD_ID, GachaPet.ITEM_POINT_CARD);

    /** ID duy nhất trong NBT component để chống đổi tên / chống trade lạm phát. */
    public static final String COMPONENT_TYPE = "gp:item_type";
    public static final String COMPONENT_OWNER = "gp:owner_uuid";
    public static final String COMPONENT_RARITY = "gp:rarity";
    public static final String COMPONENT_POINTS = "gp:points";

    // ===== Factory methods =====

    /** Tạo ItemStack Pet Key – soulbound, gắn owner UUID và rarity. */
    public static ItemStack petKey(String keyId) {
        return makeTagged(GachaPet.ITEM_PET_KEY, "§e🔑 Pet Key",
                List.of("§7– Bậc: §f" + keyId.replaceFirst(".*;", "§b"),
                        "§7– Soulbound – không giao dịch được"),
                keyId);
    }

    /** Tạo ItemStack Point Card – cộng thẳng X điểm khi dùng, có trừ thuế TNCN. */
    public static ItemStack pointCard(long points) {
        return makeTagged(GachaPet.ITEM_POINT_CARD, "💎 Thẻ Point",
                List.of("§7– Giá trị: §b" + points + " điểm",
                        "§7– Sử dụng để nhận điểm trực tiếp",
                        "§7– Thuế TNCN áp dụng khi quy đổi"),
                null, points);
    }

    /** Tạo item đã được tag component. */
    private static ItemStack makeTagged(String itemType, String displayName, List<String> lore,
                                        String extraTag, long... points) {
        ItemStack stack = new ItemStack(getItemForType(itemType));
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                Component.literal(displayName).withStyle(s -> s.withItalic(false)));
        if (lore != null && !lore.isEmpty()) {
            List<Component> lines = new ArrayList<>();
            for (String l : lore) lines.add(Component.literal(l).withStyle(s -> s.withItalic(false)));
            stack.set(net.minecraft.core.component.DataComponents.LORE, new ItemLore(lines));
        }
        var compound = new CustomData.TagBuilder();
        compound.putString(COMPONENT_TYPE, itemType);
        if (extraTag != null) compound.putString(COMPONENT_OWNER, extraTag);
        if (points.length > 0) compound.putLong(COMPONENT_POINTS, points[0]);
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, compound);
        return stack;
    }

    /** Sinh key id theo format: rarity;petIndex --> e.g. "COMMON;12". */
    public static String keyId(UUID ownerUuid, GpPetRarity rarity) {
        return rarity.name().toLowerCase() + ";" + System.nanoTime() & 0xFFFFFFFFL;
    }

    /** Sinh key id từ rarity và index. */
    public static String keyIdFromRarity(GpPetRarity rarity, int index) {
        return rarity.name().toLowerCase() + ";" + index;
    }

    /** Phân tích key id trả về rarity + index. */
    public static KeyIdParts parseKeyId(String keyId) {
        int sep = keyId.indexOf(';');
        if (sep <= 0) return new KeyIdParts(GpPetRarity.COMMON, -1);
        try {
            GpPetRarity rarity = GpPetRarity.fromString(keyId.substring(0, sep));
            int index = Integer.parseInt(keyId.substring(sep + 1));
            return new KeyIdParts(rarity, index);
        } catch (Exception e) {
            return new KeyIdParts(GpPetRarity.COMMON, -1);
        }
    }

    public record KeyIdParts(GpPetRarity rarity, int index) {}

    /** Lấy ItemStack từ slot đang cầm, kiểm tra loại item bằng component. */
    public static boolean isPetKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        var cd = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (cd == null) return false;
        var tag = cd.updateTag();
        return GachaPet.ITEM_PET_KEY.equals(tag.getString(COMPONENT_TYPE));
    }

    public static boolean isPointCard(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        var cd = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (cd == null) return false;
        var tag = cd.updateTag();
        return GachaPet.ITEM_POINT_CARD.equals(tag.getString(COMPONENT_TYPE));
    }

    public static long getPoints(ItemStack stack) {
        if (!isPointCard(stack)) return 0;
        var cd = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (cd == null) return 0;
        var tag = cd.updateTag();
        try { return tag.getLong(COMPONENT_POINTS); }
        catch (Exception e) { return 0; }
    }

    /** Ánh xạ item type string → Item instance (dùng vanilla item làm placeholder). */
    private static Item getItemForType(String type) {
        return switch (type) {
            case GachaPet.ITEM_PET_KEY -> Items.TORCH;      // Key = torch shape
            case GachaPet.ITEM_POINT_CARD -> Items.DIAMOND;  // Card = diamond shape
            default -> Items.AIR;
        };
    }

    /** Đăng ký vào BuiltInRegistries khi server start (fabric runtime). */
    public static void register() {
        // Fabric remapping: custom items cần được thêm vào registry.
        // Vì đây là server-side mod, chúng ta dùng Item subclass đơn giản.
        BuiltInRegistries.register(BuiltInRegistries.ITEM, PET_KEY_LOC, new GpPetKeyItem());
        BuiltInRegistries.register(BuiltInRegistries.ITEM, POINT_CARD_LOC, new GpPointCardItem());
    }
}
