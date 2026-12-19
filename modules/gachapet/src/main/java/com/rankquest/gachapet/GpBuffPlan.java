package com.rankquest.gachapet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kế hoạch buff potion của 1 pet - logic thuần túy (không Minecraft) để test được.
 *
 * <p>Quy tắc phân bổ theo cấp (SPEC 4.7):</p>
 * <ul>
 *   <li>Pet Thường: <b>0 buff potion</b> (perk giảm thuế vẫn giữ - đó không phải potion).</li>
 *   <li>Pet Trung Bình: 1-2 buff.</li>
 *   <li>Pet Thượng Cổ: 2-3 buff.</li>
 * </ul>
 *
 * <p>Buff derives từ attribute của từng pet (cấu hình riêng từng pet trong
 * {@link GpPetRegistry}); nếu pet có nhiều hơn trần của cấp thì cắt bớt (thứ tự ưu tiên
 * cố định), nếu ít hơn sàn thì bổ sung Speed mức nhẹ để đạt đủ số buff của cấp.</p>
 */
public final class GpBuffPlan {

    /** 1 buff: id hiệu ứng (chuẩn hoá, lowercase) + amplifier (0 = mức I). */
    public record Buff(String effectId, int amplifier) {
    }

    /** Thứ tự ưu tiên cố định khi cắt bớt buff vượt trần. */
    private static final List<String> PRIORITY = List.of(
            "strength", "speed", "resistance", "haste", "regeneration", "night_vision");

    private GpBuffPlan() {
    }

    /**
     * Tính danh sách buff cuối cùng của pet.
     *
     * @param attributes      attribute map của PetDef (giá trị string theo GpPetStatSchema)
     * @param rarity          cấp pet
     * @param minBuffs        sàn số buff theo cấp
     * @param maxBuffs        trần số buff theo cấp
     * @param maxAmplifier    trần độ mạnh theo cấp (chặn pet cấp thấp buff quá mạnh)
     */
    public static List<Buff> plan(Map<String, String> attributes, GpPetRarity rarity,
                                  int minBuffs, int maxBuffs, int maxAmplifier) {
        Map<String, Integer> derived = new LinkedHashMap<>();
        if (attributes != null && rarity != GpPetRarity.COMMON) {
            int speed = GpPetStatSchema.parseInt(attributes.get(GpPetStatSchema.ATTR_MOVEMENT_SPEED));
            if (speed > 0) {
                derived.put("speed", amplifierOf(speed, 10));
            }
            int attack = GpPetStatSchema.parseInt(attributes.get(GpPetStatSchema.ATTR_ATTACK_POWER));
            if (attack > 0) {
                derived.put("strength", amplifierOf(attack, 20));
            }
            int dr = GpPetStatSchema.parseInt(attributes.get(GpPetStatSchema.ATTR_DAMAGE_REDUCTION));
            if (dr > 0) {
                derived.put("resistance", amplifierOf(dr, 20));
            }
            int mining = GpPetStatSchema.parseInt(attributes.get(GpPetStatSchema.ATTR_MINING_EFFICIENCY));
            if (mining > 0) {
                derived.put("haste", amplifierOf(mining, 15));
            }
            double regen = parseDouble(attributes.get(GpPetStatSchema.ATTR_HEALTH_REGEN));
            if (regen > 0) {
                derived.put("regeneration", amplifierOf((int) Math.round(regen * 10), 15));
            }
            int fishing = GpPetStatSchema.parseInt(attributes.get(GpPetStatSchema.ATTR_FISHING_LUCK));
            if (fishing >= 20) {
                derived.put("night_vision", 0);
            }
        }
        // Trần amplifier theo cấp (không cho pet cấp thấp buff mạnh bất hợp lý)
        List<Buff> out = new ArrayList<>();
        for (String id : PRIORITY) {
            Integer amp = derived.get(id);
            if (amp != null) {
                out.add(new Buff(id, Math.min(Math.max(0, amp), Math.max(0, maxAmplifier))));
            }
        }
        // Cắt bớt nếu vượt trần số buff của cấp
        while (out.size() > Math.max(0, maxBuffs)) {
            out.remove(out.size() - 1);
        }
        // Bổ sung Speed nhẹ nếu dưới sàn số buff của cấp
        int safety = 0;
        while (out.size() < Math.max(0, minBuffs) && safety++ < 4) {
            out.add(new Buff("speed", Math.min(0, Math.max(0, maxAmplifier))));
        }
        return out;
    }

    private static int amplifierOf(int percent, int perAmplifier) {
        return Math.max(0, percent / Math.max(1, perAmplifier));
    }

    private static double parseDouble(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
