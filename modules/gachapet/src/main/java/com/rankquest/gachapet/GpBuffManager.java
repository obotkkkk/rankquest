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

    private GpBuffManager() {
    }

    /** Áp buff theo plan của pet đang trang bị (idempotent - không cộng dồn). */
    public static void apply(ServerPlayer player, GpPetRegistry.PetDef def) {
        if (player == null || def == null) {
            return;
        }
        GpConfig cfg = GpState.config();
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
            Holder<MobEffect> effect = effectOf(buff.effectId());
            if (effect == null) {
                continue;
            }
            player.addEffect(new MobEffectInstance(effect, FOREVER, buff.amplifier(), true, false));
            granted.put(buff.effectId(), new Applied(buff.amplifier(), System.currentTimeMillis()));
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
        Map<String, Applied> granted = GRANTED.remove(playerId);
        ServerPlayer player = onlineOf(playerId);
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

    /** Map effectId (lowercase) sang MobEffect vanilla. */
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
            default -> null;
        };
    }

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
