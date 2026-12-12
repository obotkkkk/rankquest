package com.rankquest.truyna;

/** Thay {key} trong cau thong bao bang gia tri thuc te. */
public final class TruynaText {

    private TruynaText() {
    }

    /** fill("§c{target} - {reward}", "target", "Jok", "reward", "100") */
    public static String fill(String template, String... pairs) {
        if (template == null) {
            return "";
        }
        String out = template;
        if (pairs == null) {
            return out;
        }
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i] == null) {
                continue;
            }
            out = out.replace("{" + pairs[i] + "}", pairs[i + 1] == null ? "" : pairs[i + 1]);
        }
        return out;
    }
}
