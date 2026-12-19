package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Buff từ pet đang trang bị — dùng potion effect (ổn định trên server-only mod).
 * Tự đồng bộ lại khi: join / respawn / đổi dimension / trang bị lại.
 */
public final class GpPetEffect {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final int FOREVER = 20 * 60 * 60; // 1 giờ, reapplied định kỳ

    private GpPetEffect() {
    }

    /** Áp buff theo PetDef đang trang bị. */
    public static void apply(ServerPlayer player, GpPetRegistry.PetDef def) {
        if (player == null || def == null) {
            return;
        }
        var attrs = def.attributes();
        // Tốc độ: movement_speed_percent (5 = +5% -> amplifier 0; 25 -> amplifier 1...)
        int speed = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_MOVEMENT_SPEED));
        if (speed > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.SPEED, FOREVER,
                    amplifier(speed, 10), true, false));
        }
        // Sát thương: attack_power_percent
        int attack = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_ATTACK_POWER));
        if (attack > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.STRENGTH, FOREVER,
                    amplifier(attack, 20), true, false));
        }
        // Giảm sát thương: damage_reduction_percent
        int dr = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_DAMAGE_REDUCTION));
        if (dr > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, FOREVER,
                    amplifier(dr, 20), true, false));
        }
        // Hồi máu: health_regen_per_sec
        double regen = parseDouble(attrs.get(GpPetStatSchema.ATTR_HEALTH_REGEN));
        if (regen > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, FOREVER,
                    amplifier((int) Math.round(regen * 10), 15), true, false));
        }
        // Đào nhanh: mining_efficiency_percent
        int mining = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_MINING_EFFICIENCY));
        if (mining > 0) {
            player.addEffect(new MobEffectInstance(MobEffects.HASTE, FOREVER,
                    amplifier(mining, 15), true, false));
        }
        // Câu cá + khác: fishing_luck_percent cao -> Night Vision tiện dụng
        int fishing = GpPetStatSchema.parseInt(attrs.get(GpPetStatSchema.ATTR_FISHING_LUCK));
        if (fishing >= 20) {
            player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, FOREVER, 0, true, false));
        }
        // Xp gain / fortune: metadata cho module khác đọc (không có vanilla effect tương ứng)
    }

    /** Re-apply (join/respawn/đổi dimension) - đọc pet đang trang bị. */
    public static void sync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        GpPetRegistry.PetDef def = null;
        try {
            def = GpOwnership.equippedPetDef(player.getUUID());
        } catch (RuntimeException e) {
            LOGGER.debug("[GachaPet] sync buff lỗi: {}", e.toString());
        }
        if (def != null) {
            apply(player, def);
        }
    }

    private static int amplifier(int percent, int perAmplifier) {
        return Math.max(0, Math.min(4, percent / Math.max(1, perAmplifier)));
    }

    private static double parseDouble(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Thông báo khi trang bị. */
    public static void announce(ServerPlayer player, GpPetRegistry.PetDef def) {
        if (player == null || def == null) {
            return;
        }
        player.sendSystemMessage(Component.literal(
                "§a🐾 Đã trang bị " + def.label() + " §a- buff đã kích hoạt!"));
        var taxIncome = GpPetStatSchema.parsePercent(
                def.attributes().get(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE));
        if (taxIncome.signum() > 0) {
            player.sendSystemMessage(Component.literal(String.format(
                    "§7→ Giảm §e%.0f%% §7thuế TNCN.", taxIncome.doubleValue() * 100)));
        }
    }
}
