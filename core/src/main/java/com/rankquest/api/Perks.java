package com.rankquest.api;

/** Quyen loi cua rank dang dung (anh huong toi nhiem vu). */
public record Perks(int questSlots, int cancelPerDay, int rewardBonusPct) {

    public static final Perks NONE = new Perks(0, 0, 0);

    public Perks plus(Perks other) {
        if (other == null) {
            return this;
        }
        return new Perks(questSlots + other.questSlots,
                cancelPerDay + other.cancelPerDay,
                rewardBonusPct + other.rewardBonusPct);
    }
}
