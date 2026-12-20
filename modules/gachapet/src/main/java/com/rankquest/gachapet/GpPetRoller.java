package com.rankquest.gachapet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

/**
 * Random chỉ số + buff CHO TỪNG PET (per-instance) - logic thuần túy, không Minecraft.
 *
 * <p><b>Random đúng MỘT LẦU:</b> kết quả được ghi vào {@code Pet.attributes} của Core
 * ngay lúc tạo pet (kèm dấu mốc {@code #KEY_ROLLED}); sau đó equip/unequip/relog/restart
 * chỉ ĐỌC lại, không bao giờ random lại. Hai người chơi cùng sở hữu pet cùng loại
 * vẫn có chỉ số/buff khác nhau.</p>
 *
 * <p><b>Tất cả chỉ số áp lên NGƯỜI CHƠI</b> (chủ pet) qua attribute modifier vanilla
 * ({@link GpAttributeManager}), không phải chỉ số của entity pet:</p>
 * <ul>
 *   <li>{@code stat.max_health}  - cộng máu tối đa (điểm, 2 điểm = 1 trái tim).</li>
 *   <li>{@code stat.attack_damage} - cộng sát thương (điểm).</li>
 *   <li>{@code stat.armor}       - cộng giáp (điểm).</li>
 *   <li>{@code stat.movement_speed_percent} - % tốc độ di chuyển.</li>
 *   <li>{@code stat.attack_speed_percent}   - % tốc độ đánh.</li>
 *   <li>{@code buff.<effect>}    - amplifier của buff potion (0 = mức I).</li>
 * </ul>
 *
 * <p>Nhóm (config trong {@code gachapet.json -> autoPets.groups}):</p>
 * <ul>
 *   <li><b>animal</b> (Nhóm A - động vật/dân làng): chỉ số thấp, mặc định 0 buff.</li>
 *   <li><b>monster</b> (Nhóm B - quái vật): chỉ số trung bình, 1-2 buff tiện ích/chiến đấu.</li>
 *   <li><b>boss</b> (Nhóm C - boss): chỉ số cao, 3-4 buff mạnh, trọng số gacha thấp.</li>
 * </ul>
 */
public final class GpPetRoller {

    /** Dấu mốc "đã random" - chặn random lần thứ hai (idempotent). */
    public static final String KEY_ROLLED = "rolled";
    /** Nhóm của pet (animal | monster | boss) - lưu cùng chỉ số để hiển thị. */
    public static final String KEY_GROUP = "group";
    /** Tên tuỳ chỉnh do Thẻ đổi tên Pet ghi (không đụng tên mặc định trong JSON). */
    public static final String KEY_CUSTOM_NAME = "custom_name";

    public static final String STAT_MAX_HEALTH = "stat.max_health";
    public static final String STAT_ATTACK_DAMAGE = "stat.attack_damage";
    public static final String STAT_ARMOR = "stat.armor";
    public static final String STAT_MOVE_SPEED = "stat.movement_speed_percent";
    public static final String STAT_ATTACK_SPEED = "stat.attack_speed_percent";

    private GpPetRoller() {
    }

    /** Pet đã random chưa? (đọc attributes của instance từ DB). */
    public static boolean isRolled(Map<String, String> attributes) {
        return attributes != null && "1".equals(attributes.get(KEY_ROLLED));
    }

    /**
     * Random chỉ số + buff cho pet mới theo nhóm.
     *
     * @param group animal | monster | boss
     * @param cfg   config gachapet (chỉ số nhóm + pool buff)
     * @param rnd   nguồn random (tiêm vào để test deterministically)
     * @return attribute map hoàn chỉnh (kèm KEY_ROLLED=1, KEY_GROUP)
     */
    public static Map<String, String> roll(String group, GpConfig cfg, RandomGenerator rnd) {
        GpConfig.GroupBalance g = cfg.group(group);
        Map<String, String> out = new LinkedHashMap<>();
        out.put(KEY_ROLLED, "1");
        out.put(KEY_GROUP, normalizeGroup(group));
        putIfPositive(out, STAT_MAX_HEALTH, rollDouble(rnd, g.maxHealthMin, g.maxHealthMax), 1);
        putIfPositive(out, STAT_ATTACK_DAMAGE, rollDouble(rnd, g.attackDamageMin, g.attackDamageMax), 1);
        putIfPositive(out, STAT_ARMOR, rollDouble(rnd, g.armorMin, g.armorMax), 1);
        putIfPositive(out, STAT_MOVE_SPEED, rollDouble(rnd, g.moveSpeedPercentMin, g.moveSpeedPercentMax), 1);
        putIfPositive(out, STAT_ATTACK_SPEED, rollDouble(rnd, g.attackSpeedPercentMin, g.attackSpeedPercentMax), 1);

        // ===== Buff: đúng số lượng trong [buffCountMin..buffCountMax], không trùng =====
        int min = Math.max(0, g.buffCountMin);
        int max = Math.max(min, g.buffCountMax);
        int count = min + (max > min ? rnd.nextInt(max - min + 1) : 0);
        List<String> pool = new ArrayList<>(cfg.buffPoolFor(group));
        int ampMax = Math.max(0, g.maxAmplifier);
        int guard = 0;
        while (count > 0 && !pool.isEmpty() && guard++ < 32) {
            int idx = rnd.nextInt(pool.size());
            String effectId = pool.remove(idx); // không trùng buff
            // Amplifier random trong [0..ampMax]; boss có ampMax cao hơn nên buff mạnh hơn
            int amp = ampMax > 0 ? rnd.nextInt(ampMax + 1) : 0;
            out.put("buff." + effectId, Integer.toString(amp));
            count--;
        }
        return out;
    }

    /** Ghép kết quả random vào attribute map CŨ (giữ tax/attribute của pet admin JSON). */
    public static Map<String, String> merge(Map<String, String> base, Map<String, String> rolled) {
        Map<String, String> out = new LinkedHashMap<>();
        if (base != null) {
            // Không giữ stat./buff. cũ (chỉ có ở bản thử) nhưng GIỮ mọi key khác (tax...)
            for (Map.Entry<String, String> e : base.entrySet()) {
                if (!e.getKey().startsWith("stat.") && !e.getKey().startsWith("buff.")) {
                    out.put(e.getKey(), e.getValue());
                }
            }
        }
        out.putAll(rolled);
        return out;
    }

    /** Nhóm hợp lệ, sai -> animal (an toàn). */
    public static String normalizeGroup(String group) {
        if (group == null) {
            return "animal";
        }
        return switch (group.toLowerCase(java.util.Locale.ROOT)) {
            case "monster", "b" -> "monster";
            case "boss", "c" -> "boss";
            default -> "animal";
        };
    }

    private static double rollDouble(RandomGenerator rnd, double min, double max) {
        double lo = Math.max(0, min);
        double hi = Math.max(lo, max);
        if (hi <= 0) {
            return 0;
        }
        double v = lo + rnd.nextDouble() * (hi - lo);
        // Làm tròn 1 chữ số thập phân, không vượt trần
        double rounded = Math.round(v * 10.0) / 10.0;
        return Math.min(rounded, hi);
    }

    private static void putIfPositive(Map<String, String> out, String key, double value, int scale) {
        if (value > 0) {
            out.put(key, trim(value, scale));
        }
    }

    private static String trim(double value, int scale) {
        return BigDecimalTrim.trim(value, scale);
    }

    /** Tiện ích nhỏ tránh phụ thuộc ngoài. */
    private static final class BigDecimalTrim {
        static String trim(double value, int scale) {
            return new java.math.BigDecimal(Double.toString(value))
                    .setScale(scale, java.math.RoundingMode.DOWN)
                    .stripTrailingZeros().toPlainString();
        }
    }
}
