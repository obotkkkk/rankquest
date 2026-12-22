package com.rankquest.gachapet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Thay buff PvP bị xoá bằng buff KHÁC (yêu cầu: "tự xoá + thay buff khác thay cho
 * những buff pvp bị xoá" — pet nào có buff PvP sẽ được thay bằng buff an toàn cùng số
 * lượng, cùng bậc; pet KHÔNG có buff PvP thì bỏ qua nguyên vẹn).
 *
 * <p>Luôn giữ dấu {@code rolled} — không random lại chỉ số, KHÔNG đụng stat.*.</p>
 */
public final class GpBuffReplace {

    private GpBuffReplace() {
    }

    public record Result(Map<String, String> attributes, boolean changed, int replaced) {
    }

    /** Thay các buff PvP trong attribute map bằng buff an toàn (cùng amplifier, kẹp trần nhóm). */
    public static Result replace(Map<String, String> attributes, GpConfig.GroupBalance g,
                                 List<String> safePool) {
        Map<String, String> out = new LinkedHashMap<>(attributes);
        List<Integer> removedAmps = new ArrayList<>();
        // 1) Xoá buff PvP, nhớ amplifier của từng cái
        var it = out.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            if (!e.getKey().startsWith("buff.")) {
                continue;
            }
            String effect = e.getKey().substring("buff.".length());
            if (GpConfig.PVP_BUFF_DENYLIST.contains(effect.toLowerCase(Locale.ROOT).trim())) {
                removedAmps.add(parseAmp(e.getValue()));
                it.remove();
            }
        }
        if (removedAmps.isEmpty()) {
            return new Result(out, false, 0); // không có buff PvP -> bỏ qua
        }
        // 2) Thay từng cái bằng buff an toàn CHƯA có trong pet (tránh trùng);
        //    pool cạn thì chọn random (trùng chấp nhận được - quan trọng là đủ số lượng)
        List<String> pool = new ArrayList<>();
        if (safePool != null) {
            for (String b : safePool) {
                if (b != null && !GpConfig.PVP_BUFF_DENYLIST.contains(
                        b.toLowerCase(Locale.ROOT).trim()) && !pool.contains(b)) {
                    pool.add(b);
                }
            }
        }
        int replaced = 0;
        for (int amp : removedAmps) {
            String pick = pickFresh(pool, out);
            if (pick == null) {
                break; // không có buff an toàn nào để thay (config rỗng) - bỏ phần thừa
            }
            int capped = Math.min(amp, Math.max(0, g.maxAmplifier));
            out.put("buff." + pick, Integer.toString(capped));
            replaced++;
        }
        return new Result(out, replaced > 0, replaced);
    }

    /** Chọn 1 buff chưa có trong attribute map; hết lựa chọn -> trả null. */
    private static String pickFresh(List<String> pool, Map<String, String> attrs) {
        List<String> fresh = new ArrayList<>();
        for (String b : pool) {
            if (!attrs.containsKey("buff." + b)) {
                fresh.add(b);
            }
        }
        if (fresh.isEmpty()) {
            return null;
        }
        return fresh.get(ThreadLocalRandom.current().nextInt(fresh.size()));
    }

    private static int parseAmp(String raw) {
        try {
            return Math.max(0, Math.min(4, Integer.parseInt(raw.trim())));
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
