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
                        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, false, false, false));
                    }
                }
                case "night_vision" ->
                        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 400, 0, false, false, false));
                case "speed_1" ->
                        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 0, false, false, false));
                case "speed_2" ->
                        player.addEffect(new MobEffectInstance(MobEffects.SPEED, 60, 1, false, false, false));
                case "haste_1" ->
                        player.addEffect(new MobEffectInstance(MobEffects.HASTE, 60, 0, false, false, false));
                case "water_breathing" ->
                        player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 300, 0, false, false, false));
                case "fire_resistance" ->
                        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 300, 0, false, false, false));
                case "regen_1" ->
                        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 0, false, false, false));
                default -> {
                    // ability chua ho tro -> bo qua
                }
            }
        }
    }
}
