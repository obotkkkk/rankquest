package com.rankquest.rank;

import com.rankquest.api.RankQuestAPI;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Chay "ability" cua rank dang dung (khai bao trong ranks.json: "abilities": [...]).
 *
 * Ability co san:
 *  - sneak_invisibility : dang ngoi xuong (sneak) thi tang hinh
 *  - night_vision       : nhin dem
 *  - speed_1 / speed_2  : toc do I / II
 *  - haste_1            : dao nhanh hon
 *  - water_breathing    : tho duoi nuoc
 *  - fire_resistance    : khang lua
 *  - regen_1            : hoi mau
 *
 * Ability nao chua co o day thi bo qua (de sau nay them bang cach dang ky them).
 */
public final class AbilityTicker {

    /** Id -> ten hien thi (de hien trong /me, /rank list). */
    private static final Map<String, String> KNOWN = new HashMap<>();

    static {
        KNOWN.put("sneak_invisibility", "Tàng hình khi ngồi xuống");
        KNOWN.put("night_vision", "Nhìn đêm");
        KNOWN.put("speed_1", "Tốc độ I");
        KNOWN.put("speed_2", "Tốc độ II");
        KNOWN.put("haste_1", "Đào nhanh I");
        KNOWN.put("water_breathing", "Thở dưới nước");
        KNOWN.put("fire_resistance", "Kháng lửa");
        KNOWN.put("regen_1", "Hồi máu I");
    }

    private AbilityTicker() {
    }

    public static String describe(String abilityId) {
        return KNOWN.getOrDefault(abilityId, abilityId);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) {
                return;
            }
            if (server.getTickCount() % 400 == 0) {
                CustomRankFlow.purgeExpired();
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                try {
                    apply(player);
                } catch (RuntimeException ignored) {
                    // khong de loi ability lam sap tick
                }
            }
        });
    }

    private static void apply(ServerPlayer player) {
        String name = player.getName().getString();
        List<String> abilities = RankQuestAPI.abilities(name);
        if (abilities.isEmpty()) {
            return;
        }
        for (String id : abilities) {
            switch (id) {
                case "sneak_invisibility" -> {
                    if (player.isShiftKeyDown()) {
                        ensureEffect(player, MobEffects.INVISIBILITY, 60, 0);
                    }
                }
                case "night_vision" ->
                    ensureEffect(player, MobEffects.NIGHT_VISION, 400, 0);
                case "speed_1" ->
                    ensureEffect(player, MobEffects.SPEED, 60, 0);
                case "speed_2" ->
                    ensureEffect(player, MobEffects.SPEED, 60, 1);
                case "haste_1" ->
                    ensureEffect(player, MobEffects.HASTE, 60, 0);
                case "water_breathing" ->
                    ensureEffect(player, MobEffects.WATER_BREATHING, 300, 0);
                case "fire_resistance" ->
                    ensureEffect(player, MobEffects.FIRE_RESISTANCE, 300, 0);
                case "regen_1" ->
                    ensureEffect(player, MobEffects.REGENERATION, 100, 0);
                default -> {
                    // ability chua ho tro -> bo qua
                }
            }

        }
    }

    private static void ensureEffect(ServerPlayer player,
                                     net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,
                                     int duration, int amplifier) {
        MobEffectInstance current = player.getEffect(effect);
        if (current != null && current.getDuration() > duration / 2
                && current.getAmplifier() == amplifier) {
            return;
        }
        player.addEffect(new MobEffectInstance(effect, duration, amplifier, false, false, false));
    }
}
