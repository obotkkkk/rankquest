package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;

/**
 * Quản lý hiệu ứng (buff) từ pet đang active áp dụng cho người chơi.
 * Được gọi khi:
 * - Người chơi join server / respawn
 * - Đổi dimension (Nether ↔ Overworld ↔ End)
 * - Equipping/unequipping pet
 */
public final class GpPetEffect {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    // UUID prefix để tránh xung đột với modifier khác
    private static final String MODIFIER_ID_PREFIX = "gachapet_pet_buff_";

    /**
     * Áp dụng tất cả buff từ pet đang active lên player.
     * Gọi khi player join / relog / đổi chiều không gian.
     */
    public static void onPlayerJoinOrDimensionChange(ServerPlayer player) {
        if (player == null) return;
        // Xóa bỏ buff cũ trước (nếu có)
        clearAllBuffs(player);
        // Lấy pet đang active
        var petOpt = RankQuestAPI.isServiceReady() ?
                RankQuestAPI.pets().getActivePet(player.getUUID()) : Optional.empty();
        if (petOpt.isEmpty()) return;
        var pet = petOpt.get();
        Map<String, String> attrs = pet.attributes();
        if (attrs.isEmpty()) return;
        applyFromAttributes(player, pet);
        LOGGER.info("[GachaPet] applied pet {} buffs to {}", pet.petId(), player.getName().getString());
    }

    /** Xóa toàn bộ buff từ pet của player. */
    public static void clearAllBuffs(ServerPlayer player) {
        if (player == null) return;
        var attributes = player.getAttributes();
        for (var modifierEntry : attributes.getAvailableModifiers()) {
            var mod = modifierEntry.key().value();
            // Chỉ xóa modifier có prefix của chúng ta
            if (mod.equals(Attributes.MOVEMENT_SPEED) ||
                mod.equals(Attributes.ATTACK_DAMAGE) ||
                mod.equals(Attributes.MAX_HEALTH)) {
                var entry = attributes.getInstance(mod);
                if (entry != null) {
                    for (var am : entry.getModifiers(AttributeModifier.Operation.ADDITIONAL)) {
                        if (am.id().toString().startsWith(MODIFIER_ID_PREFIX)) {
                            attributes.removeModifier(am);
                        }
                    }
                }
            }
        }
    }

    /** Áp dụng buff từ attribute map của pet. */
    private static void applyFromAttributes(ServerPlayer player, Pet pet) {
        Map<String, String> attrs = pet.attributes();
        // Movement speed
        String moveRaw = attrs.get(GpPetStatSchema.ATTR_MOVEMENT_SPEED);
        if (moveRaw != null) {
            int percent = GpPetStatSchema.parseInt(moveRaw);
            if (percent > 0) {
                double val = percent / 100.0;
                UUID modId = UUID.nameUUIDFromBytes((MODIFIER_ID_PREFIX + pet.petId() + ":speed").getBytes());
                player.addOrUpdateCustomAttributeModifier(
                        Attributes.MOVEMENT_SPEED,
                        new AttributeModifier(modId, "gp:movement", val, AttributeModifier.Operation.ADDITIONAL));
            }
        }

        // Attack power
        String atkRaw = attrs.get(GpPetStatSchema.ATTR_ATTACK_POWER);
        if (atkRaw != null) {
            int percent = GpPetStatSchema.parseInt(atkRaw);
            if (percent > 0) {
                double val = percent / 100.0;
                UUID modId = UUID.nameUUIDFromBytes((MODIFIER_ID_PREFIX + pet.petId() + ":atk").getBytes());
                player.addOrUpdateCustomAttributeModifier(
                        Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(modId, "gp:attack", val, AttributeModifier.Operation.ADDITIONAL));
            }
        }

        // Health regen – dùng mob effect
        String hrRaw = attrs.get(GpPetStatSchema.ATTR_HEALTH_REGEN);
        if (hrRaw != null) {
            try {
                double val = Double.parseDouble(hrRaw.trim());
                if (val > 0) {
                    int amplifier = (int) (val * 10) - 1; // 0.5 → amp 0, 1.0 → amp 1...
                    amplifier = Math.max(0, Math.min(255, amplifier));
                    player.addEffect(new MobEffectInstance(MobEffects.REGENERATION,
                            999999, amplifier, false, false));
                }
            } catch (Exception ignored) {}
        }

        // Fishing luck – dùng mob effect Speed/Illumination
        String flRaw = attrs.get(GpPetStatSchema.ATTR_FISHING_LUCK);
        if (flRaw != null) {
            int percent = GpPetStatSchema.parseInt(flRaw);
            if (percent > 0 && percent >= 20) {
                // Luck cao: thêm Night Vision khi câu cá
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 999999, 0, false, false));
            }
        }

        // Mining efficiency: tăng dig speed – dùng Effect Strength (tạm coi là Mining Fatigue giảm)
        String miningRaw = attrs.get(GpPetStatSchema.ATTR_MINING_EFFICIENCY);
        if (miningRaw != null) {
            int percent = GpPetStatSchema.parseInt(miningRaw);
            if (percent > 0) {
                // Tăng attack damage cũng gián tiếp tăng mining speed với một số tool
                int amp = Math.max(0, Math.min(255, percent / 10));
                player.addEffect(new MobEffectInstance(MobEffects.DIG_SLOWDOWN,
                        999999, -amp, false, false)); // Negative = boost
            }
        }

        // Damage reduction – tạm thời tăng max HP giả
        String drRaw = attrs.get(GpPetStatSchema.ATTR_DAMAGE_REDUCTION);
        if (drRaw != null) {
            int percent = GpPetStatSchema.parseInt(drRaw);
            if (percent > 0) {
                double val = percent / 100.0;
                UUID modId = UUID.nameUUIDFromBytes((MODIFIER_ID_PREFIX + pet.petId() + ":armor").getBytes());
                player.addOrUpdateCustomAttributeModifier(
                        Attributes.ARMOR,
                        new AttributeModifier(modId, "gp:dmg_reduce", val * 5, AttributeModifier.Operation.ADDITIONAL));
            }
        }

        // Fortune level – chỉ lưu trong metadata, module mine tự đọc
        // XP gain – lưu trong metadata, quest module tự đọc

        // Hiệu ứng particle thông báo
        spawnBuffParticles(player);
    }

    /** Particle burst khi buff được áp dụng. */
    private static void spawnBuffParticles(ServerPlayer player) {
        for (int i = 0; i < 12; i++) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "§e✨ Pet buff đã được kích hoạt!"));
        }
        player.level().sendParticles(ParticleTypes.GLOW,
                player.getX(), player.getY() + 1.5, player.getZ(),
                15, 0.5, 0.5, 0.5, 0.02);
    }

    private static final java.util.Optional empty = java.util.Optional.empty();
}
