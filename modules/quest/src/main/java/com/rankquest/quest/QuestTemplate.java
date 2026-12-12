package com.rankquest.quest;

/**
 * Mot mau nhiem vu trong file quests.json.
 * target: id block / entity tuy theo type; MOVE = "minecraft:distance", JUMP = "minecraft:jump".
 */
public record QuestTemplate(String id, QuestType type, Difficulty difficulty,
                            String target, int amount, int reward, boolean enabled) {

    public String targetLabel() {
        return QuestText.of(target);
    }

    public String describe() {
        return switch (type) {
            case KILL -> "Hạ gục " + amount + " " + targetLabel();
            case MINE -> "Đào " + amount + " khối " + targetLabel();
            case FARMING -> "Thu hoạch " + amount + " " + targetLabel();
            case MOVE -> "Di chuyển " + amount + " block";
            case JUMP -> "Nhảy " + amount + " lần";
        };
    }

    public String unit() {
        return switch (type) {
            case MOVE -> "block";
            case JUMP -> "lần";
            default -> targetLabel();
        };
    }
}
