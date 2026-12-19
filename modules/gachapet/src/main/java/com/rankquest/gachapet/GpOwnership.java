package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.pet.PetRarity;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;

/**
 * Cache pet đã sở hữu theo player (đọc từ PetService của Core).
 * Dùng để loại pet trùng khỏi pool quay + kiểm tra full 20/20.
 */
public final class GpOwnership {

    private static final Map<String, Set<String>> OWNED_TYPES = new ConcurrentHashMap<>();

    private GpOwnership() {
    }

    public static void refresh(UUID playerId) {
        if (playerId == null || !RankQuestAPI.isServiceReady()) {
            return;
        }
        Set<String> types = new HashSet<>();
        for (Pet pet : RankQuestAPI.pets().getPlayerPets(playerId)) {
            types.add(pet.typeId());
        }
        OWNED_TYPES.put(playerId.toString(), types);
    }

    public static Set<String> ownedTypeIds(UUID playerId) {
        String key = String.valueOf(playerId);
        Set<String> cached = OWNED_TYPES.get(key);
        if (cached == null) {
            refresh(playerId);
            cached = OWNED_TYPES.getOrDefault(key, Set.of());
        }
        return cached;
    }

    public static boolean ownsType(UUID playerId, String coreTypeId) {
        return ownedTypeIds(playerId).contains(coreTypeId);
    }

    /** Đếm pet đã sở hữu của 1 bậc (theo PetDef của module). */
    public static int countByRarity(UUID playerId, GpPetRarity rarity) {
        int count = 0;
        for (GpPetRegistry.PetDef def : GpPetRegistry.byRarity(rarity)) {
            if (ownsType(playerId, "gp_" + def.typeId())) {
                count++;
            }
        }
        return count;
    }

    /** Pet đã sở hữu theo bậc (PetDef) - dùng cho GUI quay. */
    public static Set<String> ownedCoreTypeIdsOfRarity(UUID playerId, GpPetRarity rarity) {
        Set<String> out = new HashSet<>();
        for (GpPetRegistry.PetDef def : GpPetRegistry.byRarity(rarity)) {
            if (ownsType(playerId, "gp_" + def.typeId())) {
                out.add("gp_" + def.typeId());
            }
        }
        return out;
    }

    /** Full pool 20/20 -> ô kính xanh. */
    public static boolean isFullPool(UUID playerId, GpPetRarity rarity) {
        return countByRarity(playerId, rarity) >= Math.min(GpState.config().maxPerRarity,
                GpPetRegistry.byRarity(rarity).size());
    }

    /** Pet đang active trong Core (kể cả khi cờ equipped = 0). */
    public static Pet activePet(UUID playerId) {
        if (playerId == null || !RankQuestAPI.isServiceReady()) {
            return null;
        }
        return RankQuestAPI.pets().getActivePet(playerId).orElse(null);
    }

    /** Cờ "đang trang bị" trong metadata của Core (Core không có API tháo riêng). */
    public static final String EQUIP_FLAG = "equipped";

    private static boolean isEquipped(Pet pet) {
        return pet != null && !"0".equals(pet.metadata().get(EQUIP_FLAG));
    }

    /** PetDef đang trang bị (active + cờ equipped, thuộc module này). */
    public static GpPetRegistry.PetDef equippedPetDef(UUID playerId) {
        Pet pet = activePet(playerId);
        if (pet == null || !isEquipped(pet) || !pet.typeId().startsWith("gp_")) {
            return null;
        }
        return GpPetRegistry.byTypeId(pet.typeId().substring(3)).orElse(null);
    }

    /** Kích hoạt pet theo PetDef (typeId prefix gp_) + đặt cờ equipped. */
    public static boolean activatePet(UUID playerId, String playerName, GpPetRegistry.PetDef def) {
        if (!RankQuestAPI.isServiceReady()) {
            return false;
        }
        var pets = RankQuestAPI.pets();
        String coreTypeId = "gp_" + def.typeId();
        String petId = null;
        // Đã sở hữu pet này -> chỉ cần active lại
        for (Pet pet : pets.getPlayerPets(playerId)) {
            if (pet.typeId().equals(coreTypeId)) {
                petId = pet.petId();
                break;
            }
        }
        if (petId == null) {
            Pet created = pets.createPet(playerId, playerName, coreTypeId, def.coreRarity());
            if (created == null) {
                return false;
            }
            petId = created.petId();
        }
        boolean ok = pets.setActivePet(playerId, petId);
        if (ok) {
            pets.updatePetData(playerId, petId, EQUIP_FLAG, "1");
        }
        return ok;
    }

    /** Tháo pet active (cờ equipped = 0; Core vẫn giữ active - tax provider đọc cờ này). */
    public static boolean deactivatePet(UUID playerId) {
        if (!RankQuestAPI.isServiceReady()) {
            return false;
        }
        Pet active = activePet(playerId);
        if (active == null) {
            return false;
        }
        return RankQuestAPI.pets().updatePetData(playerId, active.petId(), EQUIP_FLAG, "0");
    }

    /** Đếm rarity của Pet Core (dự phòng hiển thị). */
    public static PetRarity coreRarityOf(String coreTypeId) {
        return GpPetRegistry.byTypeId(coreTypeId.startsWith("gp_") ? coreTypeId.substring(3) : coreTypeId)
                .map(GpPetRegistry.PetDef::coreRarity)
                .orElse(PetRarity.COMMON);
    }
}
