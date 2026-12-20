package com.rankquest.gachapet;

import com.rankquest.api.pet.Pet;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Điểm cấp pet DUY NHẤT của module: random chỉ số + buff ĐÚNG MỘT LẦN rồi tạo pet
 * với attribute sẵn trong CÙNG transaction tạo pet ({@code PetService#createPet}).
 *
 * <p>Kết quả random nằm trong DB từ giây đầu - equip/unequip/relog/restart chỉ đọc lại,
 * không bao giờ random thứ hai. Nếu tạo pet thất bại thì không có gì được lưu (an toàn,
 * không có pet "trống" không chỉ số).</p>
 */
public final class GpPetGrants {

    private GpPetGrants() {
    }

    /**
     * Random + tạo pet cho người chơi.
     *
     * @return pet đã tạo (null nếu service chưa sẵn sàng / tạo thất bại / thiếu def)
     */
    public static Pet grantRolledPet(UUID playerId, String playerName,
                                     GpPetRegistry.PetDef def) {
        if (playerId == null || def == null || !com.rankquest.api.RankQuestAPI.isServiceReady()) {
            return null;
        }
        String group = GpPetRegistry.groupOf(def);
        Map<String, String> rolled = GpPetRoller.merge(Map.of(),
                GpPetRoller.roll(group, GpState.config(), ThreadLocalRandom.current()));
        try {
            return com.rankquest.api.RankQuestAPI.pets()
                    .createPet(playerId, playerName, def.coreTypeId(), def.coreRarity(), rolled);
        } catch (RuntimeException e) {
            GachaPet.LOGGER.warn("[GachaPet] cấp pet {} thất bại: {}", def.typeId(), e.toString());
            return null;
        }
    }
}
