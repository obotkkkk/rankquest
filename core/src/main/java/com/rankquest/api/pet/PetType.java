package com.rankquest.api.pet;

import java.util.List;

/**
 * Loai pet do module pet dang ky voi Core. Core chi luu du lieu, khong biet hanh vi.
 *
 * @param id          id duy nhat (vd "wolf")
 * @param displayName ten hien thi
 * @param rarity      do hiem mac dinh
 * @param maxLevel    cap toi da
 * @param abilities   danh sach ability id (dang ky qua PetService.registerAbility)
 */
public record PetType(String id,
                      String displayName,
                      PetRarity rarity,
                      int maxLevel,
                      List<String> abilities) {

    public PetType {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("pet type id khong duoc rong");
        }
        displayName = displayName == null || displayName.isBlank() ? id : displayName;
        rarity = rarity == null ? PetRarity.COMMON : rarity;
        maxLevel = Math.max(1, maxLevel);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
    }
}
