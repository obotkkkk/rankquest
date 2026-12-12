package com.rankquest.quest;

import java.util.Locale;

/** Do kho nhiem vu: 3 muc, moi muc 12 nhiem vu/ngay. */
public enum Difficulty {
    EASY("Dễ", "§a", 5, 1.0),
    NORMAL("Trung bình", "§e", 15, 2.5),
    HARD("Khó", "§c", 40, 6.0);

    private final String label;
    private final String color;
    private final int penalty;
    private final double rewardScale;

    Difficulty(String label, String color, int penalty, double rewardScale) {
        this.label = label;
        this.color = color;
        this.penalty = penalty;
        this.rewardScale = rewardScale;
    }

    public String label() {
        return label;
    }

    public String color() {
        return color;
    }

    /** Point bi tru khi qua han (co the ghi de trong config). */
    public int penalty() {
        return penalty;
    }

    public double rewardScale() {
        return rewardScale;
    }

    public static Difficulty byName(String name) {
        if (name == null) {
            return null;
        }
        String key = name.trim().toUpperCase(Locale.ROOT);
        for (Difficulty d : values()) {
            if (d.name().equals(key)) {
                return d;
            }
        }
        return null;
    }
}
