package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cache trạng thái sở hữu pet per player per rarity.
 * Dùng để:
 * - Xác định pool còn thiếu cho Key Pet mở khóa
 * - Kiểm tra full pool → đổi slot thành kính xanh
 */
public final class GpPetOwnershipCache {

    /** Player UUID → Set of owned typeIds. */
    private static final Map<String, Set<String>> OWNED = new ConcurrentHashMap<>();

    /** Reset toàn bộ (test mode). */
    public static void clearAll() {
        OWNED.clear();
    }

    /** Reload cache từ database cho player cụ thể. */
    public static void refresh(UUID playerId) {
        String key = playerId.toString();
        if (!RankQuestAPI.isServiceReady()) {
            OWNED.remove(key);
            return;
        }
        var pets = RankQuestAPI.pets().getPlayerPets(playerId);
        Set<String> set = new LinkedHashSet<>();
        for (var pet : pets) {
            set.add(pet.typeId());
        }
        OWNED.put(key, set);
    }

    /** Lấy tập loại pet đã sở hữu của player. */
    public static Set<String> getOwnedTypes(UUID playerId) {
        String key = playerId.toString();
        if (!OWNED.containsKey(key)) {
            refresh(playerId);
        }
        return Set.copyOf(OWNED.getOrDefault(key, Collections.emptySet()));
    }

    /** Kiểm tra player đã có pet typeId chưa. */
    public static boolean hasType(UUID playerId, String typeId) {
        return getOwnedTypes(playerId).contains(typeId);
    }

    /** Đếm số pet sở hữu theo rarity. */
    public static int countByRarity(UUID playerId, GpPetRarity rarity) {
        var pets = RankQuestAPI.isServiceReady() ?
                RankQuestAPI.pets().getPlayerPets(playerId) : List.of();
        int count = 0;
        for (var pet : pets) {
            var typeOpt = RankQuestAPI.isServiceReady() ?
                    RankQuestAPI.pets().petType(pet.typeId()) : Optional.empty();
            if (typeOpt.isPresent() && typeOpt.get().rarity() == com.rankquest.api.pet.PetRarity.valueOf(rarity.name())) {
                count++;
            }
        }
        return count;
    }

    /** Số pet cần để đạt full pool cho một rarity. */
    public static int remainingForRarity(UUID playerId, GpPetRarity rarity) {
        int maxPerRarity = GpConfig.INSTANCE.maxPerRarity;
        int current = countByRarity(playerId, rarity);
        return Math.max(0, maxPerRarity - current);
    }

    /** Kiểm tra full pool cho rarity. */
    public static boolean isFullPool(UUID playerId, GpPetRarity rarity) {
        return remainingForRarity(playerId, rarity) <= 0;
    }
}
