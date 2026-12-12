package com.rankquest.rank;

import com.rankquest.api.Perks;

import java.util.List;

/** Mot rank trong file ranks.json (sua duoc truc tiep trong config/rankquest/ranks/ranks.json). */
public record RankDef(String id, String name, String displayName, String prefix, String color, String color2,
                      int tier, int level, String roman, int price, String description,
                      List<String> benefits, boolean cosmeticEntitlement, boolean enabled, int order,
                      Perks perks, List<String> abilities) {

    /** Hieu ung/kha nang cua rank (vd. "sneak_invisibility", "night_vision"). */
    public List<String> abilitiesSafe() {
        return abilities == null ? List.of() : abilities;
    }

    public boolean isCustom() {
        return id != null && id.startsWith("custom:");
    }
}
