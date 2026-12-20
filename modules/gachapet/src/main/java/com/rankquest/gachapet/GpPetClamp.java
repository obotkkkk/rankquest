package com.rankquest.gachapet;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Kẹp (clamp) dữ liệu pet ĐÃ RANDOM về trần cân bằng hiện tại — logic thuần túy, test được.
 *
 * <p>Mục đích (hướng A đã chốt): pet cũ roll khi trần còn cao (vd boss +19.3 máu) bị
 * dữ liệu DB thừa trần — gameplay đã được chặn bởi clamp áp-thời-gian (GpAttributeManager),
 * nhưng GUI vẫn hiện số cũ. Lệnh {@code /rq gachapet clampall} dùng class này để ghi lại
 * dữ liệu DB cho khớp, một lần, có backup.</p>
 *
 * <p>Quy tắc: CHỈ hạ giá trị vượt trần (không tăng, không random lại); amplifier clamp
 * theo nhóm; buff KHÔNG thuộc pool hiện tại (vd strength cũ) bị XOÁA.</p>
 */
public final class GpPetClamp {

    private GpPetClamp() {
    }

    public record Result(Map<String, String> clamped, boolean changed, int removedBuffs) {
    }

    /** Kẹp attribute map của 1 pet theo nhóm + pool cho phép. */
    public static Result clamp(Map<String, String> attributes, GpConfig.GroupBalance g,
                               Set<String> allowedEffects) {
        Map<String, String> out = new LinkedHashMap<>(attributes);
        boolean changed = false;
        int removedBuffs = 0;

        // 1) Stat: chỉ HẠ khi vượt trần nhóm
        changed |= clampStat(out, GpPetRoller.STAT_MAX_HEALTH, g.maxHealthMax);
        changed |= clampStat(out, GpPetRoller.STAT_ATTACK_DAMAGE, g.attackDamageMax);
        changed |= clampStat(out, GpPetRoller.STAT_ARMOR, g.armorMax);
        changed |= clampStat(out, GpPetRoller.STAT_MOVE_SPEED, g.moveSpeedPercentMax);
        changed |= clampStat(out, GpPetRoller.STAT_ATTACK_SPEED, g.attackSpeedPercentMax);

        // 2) Buff: xoá effect ngoài pool; amplifier clamp theo nhóm
        var it = out.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            if (!e.getKey().startsWith("buff.")) {
                continue;
            }
            String effect = e.getKey().substring("buff.".length());
            if (!allowedEffects.contains(effect)) {
                it.remove();
                changed = true;
                removedBuffs++;
                continue;
            }
            int amp = parseAmp(e.getValue());
            int capped = Math.min(amp, Math.max(0, g.maxAmplifier));
            if (capped != amp) {
                e.setValue(Integer.toString(capped));
                changed = true;
            }
        }
        return new Result(out, changed, removedBuffs);
    }

    private static boolean clampStat(Map<String, String> out, String key, double max) {
        String raw = out.get(key);
        if (raw == null) {
            return false;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            if (Double.isNaN(v) || Double.isInfinite(v) || v < 0) {
                return false;
            }
            double capped = Math.min(v, Math.max(0, max));
            if (capped < v) {
                out.put(key, trim(capped));
                return true;
            }
            return false;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static int parseAmp(String raw) {
        try {
            return Math.max(0, Math.min(4, Integer.parseInt(raw.trim())));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String trim(double v) {
        return new java.math.BigDecimal(Double.toString(v))
                .setScale(1, java.math.RoundingMode.DOWN)
                .stripTrailingZeros().toPlainString();
    }
}
