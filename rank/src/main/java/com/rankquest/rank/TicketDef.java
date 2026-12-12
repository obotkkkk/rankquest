package com.rankquest.rank;

import com.rankquest.api.Perks;

/**
 * Mot loai ve tao rank rieng trong /shopvip.
 *
 * Moi ve = 1 bo chi so khac nhau (slot nhiem vu, luot huy, % thuong), mau + ky hieu rieng.
 * Gia ve dat hon rank tuong ung trong /rank va cho chi so cao hon (toi da +5/+5/+45%).
 */
public record TicketDef(
        String id,
        String name,
        String alias,
        int price,
        String color,
        String symbol,
        int questSlots,
        int cancelPerDay,
        int rewardBonusPct,
        int maxNameLen,
        boolean enabled,
        int order
) {

    public Perks perks() {
        return new Perks(questSlots, cancelPerDay, rewardBonusPct);
    }

    /** Tien to cho rank tu tao bang ve nay, vd: "§d§l❖ Tên Rank ❖§r". */
    public String prefixFor(String display) {
        return "§" + color + "§l" + symbol + " " + display + " " + symbol + "§r";
    }

    public String shortName() {
        return alias == null || alias.isBlank() ? name : alias;
    }
}
