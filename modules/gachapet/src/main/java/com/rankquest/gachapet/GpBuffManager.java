package com.rankquest.gachapet;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quản lý buff potion do Pet cấp - có <b>theo dõi nguồn</b> (source tracking).
 *
 * <p>Vấn đề của cách cũ (gỡ theo tên effect) là xoá nhầm effect từ nguồn khác
 * (potion người chơi uống, beacon, mod khác...). Cách làm đúng:</p>
 * <ul>
 *   <li>Khi áp buff, ghi lại (effect, amplifier, thời điểm áp) vào sổ theo dõi.</li>
 *   <li>Khi gỡ, CHỈ gỡ effect mà trạng thái hiện tại trùng khớp với cái mình đã cấp
 *       (cùng amplifier và còn trong thời hạn áp). Nếu người chơi đã uống potion khác
 *       đè lên thì KHÔNG gỡ.</li>
 *   <li>Không cộng dồn: luôn áp đúng 1 amplifier xác định theo plan; reapplied định kỳ
 *       thay vì thêm mới.</li>
 * </ul>
 */
public final class GpBuffManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    /** Thời gian 1 lần áp (1 giờ) - reapplied định kỳ nên không bao giờ hết giữa chừng. */
    private static final int FOREVER = 20 * 60 * 60;

    /** Buff đã cấp cho 1 player. */
    private record Applied(int amplifier, long appliedAtMs) {
    }

    /** playerId -> (effectId -> Applied). */
    private static final Map<UUID, Map<String, Applied>> GRANTED = new ConcurrentHashMap<>();
    /** v3: player -> petId đang áp (để gỡ đúng attribute modifier khi tháo pet). */
    private static final Map<UUID, String> APPLIED_PET = new ConcurrentHashMap<>();

    private GpBuffManager() {
    }

    /** Áp buff theo plan của pet đang trang bị (idempotent - không cộng dồn).
     *  <p>v3: nếu pet instance đã được random MỘT LẦN (dấu {@code rolled} trong
     *  Pet.attributes) thì dùng ĐÚNG buff/chỉ số đã lưu - không suy lại, không random lại;
     *  chỉ số attribute (stat.*) áp lên chủ nhân qua {@link GpAttributeManager}.</p> */
    public static void apply(ServerPlayer player, GpPetRegistry.PetDef def) {
        if (player == null || def == null) {
            return;
        }
        GpConfig cfg = GpState.config();
        // ===== v3: pet instance đã random -> dùng kết quả đã lưu =====
        com.rankquest.api.pet.Pet pet = GpOwnership.activePet(player.getUUID());
        if (pet != null && pet.typeId().equals(def.coreTypeId())
                && GpPetRoller.isRolled(pet.attributes())) {
            // v3.1 FIX "đổi pet vẫn nhận hiệu ứng pet cũ": GỠ SẠCH buff potion + attribute
            // modifier của pet TRƯỚC (remove chỉ gỡ đúng effect mình đã cấp + modifier có
            // Identifier của pet đó) rồi mới áp pet mới. Trước đây granted.clear() chỉ xoá
            // SỔ theo dõi mà không gỡ effect thật -> buff cũ dính vĩnh viễn, không gỡ được.
            remove(player.getUUID());
            // amplifier CŨ bị clamp theo trần nhóm hiện tại (pet cũ quá mạnh tự nerf)
            GpConfig.GroupBalance g = cfg.group(pet.attributes().getOrDefault(
                    GpPetRoller.KEY_GROUP, "animal"));
            applyInstance(player, pet, def, g.maxAmplifier);
            return;
        }
        // ===== Legacy: pet cũ chưa random (giữ nguyên hành vi - không random lại) =====
        int minBuffs;
        int maxBuffs;
        int maxAmp;
        switch (def.rarity()) {
            case UNCOMMON -> {
                minBuffs = cfg.uncommonBuffMin;
                maxBuffs = cfg.uncommonBuffMax;
                maxAmp = cfg.uncommonMaxAmplifier;
            }
            case RARE -> {
                minBuffs = cfg.rareBuffMin;
                maxBuffs = cfg.rareBuffMax;
                maxAmp = cfg.rareMaxAmplifier;
            }
            default -> {
                // Pet Thường: 0 buff potion
                remove(player.getUUID());
                return;
            }
        }
        List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(def.attributes(), def.rarity(),
                minBuffs, maxBuffs, maxAmp);
        Map<String, Applied> granted = GRANTED.computeIfAbsent(player.getUUID(),
                k -> new ConcurrentHashMap<>());
        for (GpBuffPlan.Buff buff : buffs) {
            // CHẶN buff PvP (speed/regen/resistance...) - pet không cấp được loại này
            if (GpConfig.PVP_BUFF_DENYLIST.contains(buff.effectId().toLowerCase(java.util.Locale.ROOT))) {
                continue;
            }
            Holder<MobEffect> effect = effectOf(buff.effectId());
            if (effect == null) {
                continue;
            }
            player.addEffect(new MobEffectInstance(effect, FOREVER, buff.amplifier(), true, false));
            granted.put(buff.effectId(), new Applied(buff.amplifier(), System.currentTimeMillis()));
        }
    }

    /**
     * v3: áp buff + chỉ số ĐÃ RANDOM của pet instance (từ Pet.attributes).
     * Idempotent: amplifier luôn bằng giá trị đã lưu nên không cộng dồn; attribute
     * modifier dùng Identifier đạo hàm từ petId nên add lại là thay thế.
     */
    private static void applyInstance(ServerPlayer player, com.rankquest.api.pet.Pet pet,
                                      GpPetRegistry.PetDef def, int amplifierCap) {
        // v1.13.14: CHẶN hẳn chỉ số attribute (stat.*) áp lên chủ nhân — pet trang bị
        // KHÔNG còn cộng máu/sát thương/giáp/tốc đánh/tốc chạy (PvP công bằng).
        // Xoá luôn modifier cũ của pet đang áp (nếu có) thay vì apply mới.
        GpAttributeManager.clear(player, pet.petId());
        APPLIED_PET.put(player.getUUID(), pet.petId());
        Map<String, Applied> granted = GRANTED.computeIfAbsent(player.getUUID(),
                k -> new ConcurrentHashMap<>());
        granted.clear(); // re-assert đúng bộ buff đã lưu (không tích tụ key cũ)
        for (Map.Entry<String, String> e : pet.attributes().entrySet()) {
            if (!e.getKey().startsWith("buff.")) {
                continue;
            }
            String effectId = e.getKey().substring("buff.".length());
            // CHẶN buff PvP đã lưu trong DB của pet cũ - không áp lại nữa
            if (GpConfig.PVP_BUFF_DENYLIST.contains(effectId.toLowerCase(java.util.Locale.ROOT))) {
                continue;
            }
            Holder<MobEffect> effect = effectOf(effectId);
            if (effect == null) {
                if (WARNED_UNKNOWN_EFFECTS.add(effectId)) {
                    LOGGER.warn("[GachaPet] buff '{}' không hỗ trợ - bỏ qua (pet {}) [chỉ báo 1 lần]",
                            effectId, pet.petId());
                }
                continue;
            }
            int amp = Math.min(parseAmplifier(e.getValue()), Math.max(0, amplifierCap));
            player.addEffect(new MobEffectInstance(effect, FOREVER, amp, true, false));
            granted.put(effectId, new Applied(amp, System.currentTimeMillis()));
        }
    }

    /** Parse amplifier từ attribute đã random; sai format -> 0, trần 0..4. */
    private static int parseAmplifier(String raw) {
        try {
            return Math.max(0, Math.min(4, Integer.parseInt(raw.trim())));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /**
     * Reassert buff định kỳ (đi theo tick của pet) - giữ buff đúng plan,
     * không cộng dồn vì amplifier luôn bằng plan.
     */
    public static void reassert(ServerPlayer player, GpPetRegistry.PetDef def) {
        apply(player, def);
    }

    /**
     * Gỡ TOÀN BỘ buff do pet cấp cho player - chỉ gỡ những effect mà trạng thái hiện
     * tại trùng với cái mình đã cấp (không xoá effect từ nguồn khác).
     */
    public static void remove(UUID playerId) {
        if (playerId == null) {
            return;
        }
        // v3: gỡ attribute modifier của pet đang áp (nếu có) - chỉ gỡ modifier của mình
        String appliedPetId = APPLIED_PET.remove(playerId);
        Map<String, Applied> granted = GRANTED.remove(playerId);
        ServerPlayer player = onlineOf(playerId);
        if (player != null && appliedPetId != null) {
            GpAttributeManager.clear(player, appliedPetId);
        }
        if (player == null || granted == null || granted.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Applied> entry : granted.entrySet()) {
            Holder<MobEffect> effect = effectOf(entry.getKey());
            if (effect == null) {
                continue;
            }
            Applied applied = entry.getValue();
            MobEffectInstance current = player.getEffect(effect);
            if (current == null) {
                continue; // đã hết/là effect ngắn khác - không làm gì
            }
            boolean sameAmp = current.getAmplifier() == applied.amplifier();
            boolean stillOurs = current.getDuration() >= FOREVER - 5_000
                    || current.isInfiniteDuration();
            if (sameAmp && stillOurs) {
                player.removeEffect(effect);
            }
            // Ngược lại: effect đã bị nguồn khác đè lên -> giữ nguyên
        }
    }

    /** Player online theo UUID (null nếu offline). */
    private static ServerPlayer onlineOf(UUID playerId) {
        var server = com.rankquest.api.RankQuestAPI.server();
        return server == null ? null : server.getPlayerList().getPlayer(playerId);
    }

    /** Map effectId (lowercase) sang MobEffect vanilla.
     *  v3.1 FIX spam log "buff 'water_breathing' không hỗ trợ": pool util v3 có
     *  water_breathing/jump_boost/fire_resistance nhưng map cũ thiếu -> WARN mỗi lần
     *  re-assert. Giờ map ĐỦ; warn chỉ in 1 lần cho mỗi effect lạ (không spam). */
    static Holder<MobEffect> effectOf(String id) {
        if (id == null) {
            return null;
        }
        return switch (id) {
            case "speed" -> MobEffects.SPEED;
            case "strength" -> MobEffects.STRENGTH;
            case "resistance" -> MobEffects.RESISTANCE;
            case "haste" -> MobEffects.HASTE;
            case "regeneration" -> MobEffects.REGENERATION;
            case "night_vision" -> MobEffects.NIGHT_VISION;
            case "jump_boost", "jump" -> MobEffects.JUMP_BOOST;
            case "water_breathing" -> MobEffects.WATER_BREATHING;
            case "fire_resistance" -> MobEffects.FIRE_RESISTANCE;
            default -> null;
        };
    }

    /** Effect lạ đã warn (chỉ warn 1 lần - không spam log mỗi lần re-assert). */
    private static final java.util.Set<String> WARNED_UNKNOWN_EFFECTS =
            ConcurrentHashMap.newKeySet();

    /** Dọn sổ khi player thoát (buff sẽ tự mất cùng entity). */
    public static void forget(UUID playerId) {
        if (playerId != null) {
            GRANTED.remove(playerId);
        }
    }

    public static void clearAll() {
        GRANTED.clear();
    }

    /** Số loại effect đang theo dõi của 1 player (test/chẩn đoán). */
    public static int grantedCount(UUID playerId) {
        Map<String, Applied> granted = playerId == null ? null : GRANTED.get(playerId);
        return granted == null ? 0 : granted.size();
    }
}
