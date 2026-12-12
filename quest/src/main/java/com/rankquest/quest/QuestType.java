package com.rankquest.quest;

import java.util.Locale;

/**
 * Loai nhiem vu. Khong con FISHING (da bo theo yeu cau), them MOVE (di chuyen) va JUMP (nhay).
 */
public enum QuestType {
    KILL("Killing", "Tiêu diệt"),
    MINE("Mining", "Khai thác"),
    FARMING("Farming", "Thu hoạch"),
    MOVE("Movement", "Di chuyển"),
    JUMP("Jumping", "Nhảy");

    private final String code;
    private final String label;

    QuestType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static QuestType byCode(String code) {
        if (code == null) {
            return null;
        }
        String key = code.trim().toUpperCase(Locale.ROOT);
        for (QuestType t : values()) {
            if (t.name().equals(key) || t.code.toUpperCase(Locale.ROOT).equals(key)) {
                return t;
            }
        }
        return null;
    }
}
