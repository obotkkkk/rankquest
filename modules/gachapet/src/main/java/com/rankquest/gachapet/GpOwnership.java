package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.pet.PetRarity;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cache pet đã sở hữu theo player (đọc bất đồng bộ từ PetService của Core).
 *
 * <p><b>Luồng thread (SPEC I9 - không query DB trên server thread):</b></p>
 * <ul>
 *   <li>{@link #refreshAsync} đọc DB trên thread DB rồi cập nhật cache + callback
 *       về server thread - GUI/event trên server thread chỉ đọc cache.</li>
 *   <li>Dữ liệu cũ trong cache vẫn dùng được khi DB chưa trả lời (không block).</li>
 * </ul>
 */
public final class GpOwnership {

    private static final Map<String, Set<String>> OWNED_TYPES = new ConcurrentHashMap<>();
    /** Pet active mới nhất của mỗi player (Optional.empty = chưa có/không trang bị). */
    private static final Map<String, Optional<Pet>> ACTIVE_PET = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_REFRESH = new ConcurrentHashMap<>();
    /** Chu kỳ tự làm mới cache khi pet đang được theo dõi (ticks ~ 2s). */
    public static final long REFRESH_PERIOD_MS = 2_500L;

    private GpOwnership() {
    }

    /** Đọc pet từ DB trên thread DB, cập nhật cache rồi callback trên server thread (tuỳ chọn). */
    public static void refreshAsync(UUID playerId, Runnable onReady) {
        if (playerId == null || !RankQuestAPI.isServiceReady()) {
            if (onReady != null) {
                onReady.run();
            }
            return;
        }
        LAST_REFRESH.put(playerId.toString(), System.currentTimeMillis());
        var pets = RankQuestAPI.pets();
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            if (onReady != null) {
                onReady.run();
            }
            return;
        }
        db.async("gachapet.ownership." + playerId, () -> {
            // Đang trên thread DB: các hàm sync của PetService chạy nội tuyến, không block server
            java.util.List<Pet> list = pets.getPlayerPets(playerId);
            Optional<Pet> active = pets.getActivePet(playerId);
            Set<String> types = new HashSet<>();
            for (Pet pet : list) {
                types.add(pet.typeId());
            }
            OWNED_TYPES.put(playerId.toString(), types);
            ACTIVE_PET.put(playerId.toString(), active);
            var server = RankQuestAPI.server();
            if (onReady != null) {
                if (server != null) {
                    server.execute(onReady);
                } else {
                    onReady.run();
                }
            }
        });
    }

    /** Tiện lợi: chỉ làm mới cache không cần callback. */
    public static void refresh(UUID playerId) {
        refreshAsync(playerId, null);
    }

    /** Cache quá hạn chưa refresh (dùng bởi tick định kỳ của pet đang theo dõi). */
    public static boolean isStale(UUID playerId) {
        Long last = LAST_REFRESH.get(String.valueOf(playerId));
        return last == null || System.currentTimeMillis() - last > REFRESH_PERIOD_MS;
    }

    /** Set loại pet đã sở hữu từ cache (không DB). Refresh chưa xong -> set rỗng tạm thời. */
    public static Set<String> ownedTypeIds(UUID playerId) {
        return OWNED_TYPES.getOrDefault(String.valueOf(playerId), Set.of());
    }

    /** Pet active từ cache (không DB). */
    public static Optional<Pet> activePetCached(UUID playerId) {
        return ACTIVE_PET.getOrDefault(String.valueOf(playerId), Optional.empty());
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

    /** Pet đang active trong Core (kể cả khi cờ equipped = 0) - từ cache. */
    public static Pet activePet(UUID playerId) {
        return activePetCached(playerId).orElse(null);
    }

    /** Cờ "đang trang bị" trong metadata của Core (Core không có API tháo riêng). */
    public static final String EQUIP_FLAG = "equipped";

    private static boolean isEquipped(Pet pet) {
        return pet != null && !"0".equals(pet.metadata().get(EQUIP_FLAG));
    }

    /** PetDef đang trang bị (active + cờ equipped, thuộc module này) - từ cache. */
    public static GpPetRegistry.PetDef equippedPetDef(UUID playerId) {
        Pet pet = activePet(playerId);
        if (pet == null || !isEquipped(pet) || !pet.typeId().startsWith("gp_")) {
            return null;
        }
        return GpPetRegistry.byTypeId(pet.typeId().substring(3)).orElse(null);
    }

    /** Kích hoạt pet theo PetDef (typeId prefix gp_) + đặt cờ equipped.
     *  Gọi trên server thread; ghi DB bất đồng bộ qua PetService (nội bộ thread DB).
     *  Trả về false ngay nếu service chưa sẵn sàng. */
    public static boolean activatePet(UUID playerId, String playerName, GpPetRegistry.PetDef def) {
        if (!RankQuestAPI.isServiceReady()) {
            return false;
        }
        var pets = RankQuestAPI.pets();
        String coreTypeId = "gp_" + def.typeId();
        String petId = null;
        // Đã sở hữu pet này -> chỉ cần active lại (chống tạo pet trùng khi spam)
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
            // Cập nhật cache ĐỒNG BỘ ngay (không chờ refresh async) - tick nhìn thấy
            // trang bị ngay, không sinh pet trùng/kẹt trạng thái cũ
            cacheActivePet(playerId, petId, "1");
            refresh(playerId);
        }
        return ok;
    }

    /** Đổi cờ equipped trong cache ngay lập tức (bản ghi Pet bất biến -> dựng lại). */
    private static void cacheActivePet(UUID playerId, String petId, String equippedFlag) {
        Pet cached = ACTIVE_PET.getOrDefault(String.valueOf(playerId), Optional.empty()).orElse(null);
        if (cached == null || !cached.petId().equals(petId)) {
            return;
        }
        java.util.Map<String, String> metadata = new java.util.LinkedHashMap<>(cached.metadata());
        metadata.put(EQUIP_FLAG, equippedFlag);
        Pet updated = new Pet(cached.petId(), cached.ownerUuid(), cached.ownerName(),
                cached.typeId(), cached.level(), cached.experience(), cached.rarity(),
                true, cached.attributes(), cached.abilities(), metadata,
                cached.createdAt(), System.currentTimeMillis());
        ACTIVE_PET.put(String.valueOf(playerId), Optional.of(updated));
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
        boolean ok = RankQuestAPI.pets().updatePetData(playerId, active.petId(), EQUIP_FLAG, "0");
        if (ok) {
            // Cập nhật cache ĐỒNG BỘ: tick thấy def == null ngay -> KHÔNG respawn pet
            // cạnh người chơi sau khi tháo (bug "tháo xong pet lại spawn cạnh t")
            cacheActivePet(playerId, active.petId(), "0");
            refresh(playerId);
        }
        return ok;
    }

    /** Dọn cache khi người chơi thoát (tránh giữ RAM vô ích). */
    public static void forget(UUID playerId) {
        if (playerId == null) {
            return;
        }
        OWNED_TYPES.remove(playerId.toString());
        ACTIVE_PET.remove(playerId.toString());
        LAST_REFRESH.remove(playerId.toString());
    }

    /** Đếm rarity của Pet Core (dự phòng hiển thị). */
    public static PetRarity coreRarityOf(String coreTypeId) {
        return GpPetRegistry.byTypeId(coreTypeId.startsWith("gp_") ? coreTypeId.substring(3) : coreTypeId)
                .map(GpPetRegistry.PetDef::coreRarity)
                .orElse(PetRarity.COMMON);
    }
}
