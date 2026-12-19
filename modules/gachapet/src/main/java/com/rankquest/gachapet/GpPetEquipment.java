package com.rankquest.gachapet;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Map;

/**
 * Trang bị hiển thị trực tiếp trên mô hình Pet (SPEC 4.8).
 *
 * <p>Nguồn cấu hình: {@code gachapet.json} - {@code equipmentByRarity} (bộ mặc định theo
 * cấp) và {@code petEquipment} (ghi đè theo từng typeId pet). Không thay đổi UUID pet,
 * không đổi hitbox, không hỏng AI (pet đã NoAI); trang bị được áp lại mỗi lần spawn nên
 * restart server không mất. Drop chance = 0 → pet bị đánh không rơi trang bị.</p>
 *
 * <p><b>Tương thích mob:</b> mỗi key trang bị thử lần lượt các slot phù hợp; nếu loại mob
 * không hỗ trợ (ví dụ cá không đội mũ) thì bỏ qua an toàn - không crash, không lỗi.</p>
 */
public final class GpPetEquipment {

    private GpPetEquipment() {
    }

    /** Áp trang bị config lên mob pet. Gọi sau khi spawn, trên server thread. */
    public static void apply(Mob mob, GpPetRegistry.PetDef def) {
        if (mob == null || def == null) {
            return;
        }
        Map<String, String> equipment = GpState.config().equipmentFor(def);
        if (equipment.isEmpty()) {
            return;
        }
        applyKey(mob, equipment.get("head"), List.of(EquipmentSlot.HEAD));
        // "chest": mob có body slot (sói/ngựa) ưu tiên body, ngược lại thử chest thường
        applyKey(mob, equipment.get("chest"), List.of(EquipmentSlot.BODY, EquipmentSlot.CHEST));
        applyKey(mob, equipment.get("legs"), List.of(EquipmentSlot.LEGS));
        // các dòng ghi "boots" hoặc "feet" đều chấp nhận
        applyKey(mob, equipment.get("boots"), List.of(EquipmentSlot.FEET));
        applyKey(mob, equipment.get("feet"), List.of(EquipmentSlot.FEET));
        applyKey(mob, equipment.get("mainhand"), List.of(EquipmentSlot.MAINHAND));
        applyKey(mob, equipment.get("offhand"), List.of(EquipmentSlot.OFFHAND));
    }

    private static void applyKey(Mob mob, String itemId, List<EquipmentSlot> slots) {
        if (itemId == null || itemId.isBlank()) {
            return;
        }
        ItemStack stack = itemOf(itemId);
        if (stack.isEmpty()) {
            // Item id không tồn tại -> bỏ qua an toàn (không crash Gacha/Pet)
            return;
        }
        for (EquipmentSlot slot : slots) {
            try {
                mob.setItemSlot(slot, stack.copy());
                // Chặn rơi trang bị khi bị đánh / chết
                mob.setDropChance(slot, 0.0f);
                if (!mob.getItemBySlot(slot).isEmpty()) {
                    return; // mob nhận được trang bị ở slot này -> xong
                }
            } catch (Exception ignored) {
                // Loại mob không hỗ trợ slot này -> thử slot kế tiếp / bỏ qua
            }
        }
    }

    private static ItemStack itemOf(String id) {
        try {
            Identifier identifier = Identifier.parse(id.trim().toLowerCase(java.util.Locale.ROOT));
            Item item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(identifier);
            if (item == null || item == Items.AIR) {
                return ItemStack.EMPTY;
            }
            return new ItemStack(item);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    /** Mô tả trang bị để hiển thị lore GUI. */
    public static String describe(GpPetRegistry.PetDef def) {
        Map<String, String> equipment = GpState.config().equipmentFor(def);
        if (equipment.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        append(sb, "Mũ", equipment.get("head"));
        append(sb, "Giáp", firstOf(equipment, "chest"));
        append(sb, "Quần", equipment.get("legs"));
        append(sb, "Giày", firstOf(equipment, "boots", "feet"));
        append(sb, "Tay", firstOf(equipment, "mainhand"));
        append(sb, "Tay phụ", equipment.get("offhand"));
        return sb.toString().trim();
    }

    private static String firstOf(Map<String, String> map, String... keys) {
        for (String key : keys) {
            String value = map.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static void append(StringBuilder sb, String label, String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return;
        }
        String shortName = itemId;
        int colon = itemId.indexOf(':');
        if (colon >= 0) {
            shortName = itemId.substring(colon + 1);
        }
        shortName = shortName.replace('_', ' ');
        if (sb.length() > 0) {
            sb.append("§7, ");
        }
        sb.append("§f").append(label).append(": §e").append(shortName);
    }
}
