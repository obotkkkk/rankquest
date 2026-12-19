package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

/**
 * Buff từ pet đang trang bị — ủy thác cho {@link GpBuffManager} (theo dõi nguồn,
 * phân bổ buff theo cấp pet, không cộng dồn, không xoá effect từ nguồn khác).
 * Tự đồng bộ lại khi: join / respawn / đổi dimension / trang bị lại.
 */
public final class GpPetEffect {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private GpPetEffect() {
    }

    /** Áp buff theo PetDef đang trang bị (ủy quyền GpBuffManager). */
    public static void apply(ServerPlayer player, GpPetRegistry.PetDef def) {
        try {
            GpBuffManager.apply(player, def);
        } catch (RuntimeException e) {
            LOGGER.warn("[GachaPet] áp buff lỗi: {}", e.toString());
        }
    }

    /** Re-apply (join/respawn/đổi dimension) - đọc pet đang trang bị từ cache. */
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
        } else {
            // Không pet trang bị -> đảm bảo không còn buff pet cũ (theo dõi nguồn an toàn)
            GpBuffManager.remove(player.getUUID());
        }
    }

    /** Gỡ buff khi tháo pet. */
    public static void clear(UUID playerId) {
        GpBuffManager.remove(playerId);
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
        var buffs = GpBuffPlan.plan(def.attributes(), def.rarity(),
                buffMin(def.rarity()), buffMax(def.rarity()), buffAmpMax(def.rarity()));
        if (buffs.isEmpty()) {
            player.sendSystemMessage(Component.literal("§7→ Pet bậc Thường không có buff potion."));
        } else {
            StringBuilder line = new StringBuilder("§7→ Buff: ");
            for (int i = 0; i < buffs.size(); i++) {
                if (i > 0) {
                    line.append("§7, ");
                }
                line.append("§e").append(vietnameseName(buffs.get(i).effectId()));
                if (buffs.get(i).amplifier() > 0) {
                    line.append(" ").append(buffs.get(i).amplifier() + 1);
                }
            }
            player.sendSystemMessage(Component.literal(line.toString()));
        }
    }

    static int buffMin(GpPetRarity rarity) {
        return rarity == GpPetRarity.UNCOMMON ? GpState.config().uncommonBuffMin
                : rarity == GpPetRarity.RARE ? GpState.config().rareBuffMin : 0;
    }

    static int buffMax(GpPetRarity rarity) {
        return rarity == GpPetRarity.UNCOMMON ? GpState.config().uncommonBuffMax
                : rarity == GpPetRarity.RARE ? GpState.config().rareBuffMax : 0;
    }

    static int buffAmpMax(GpPetRarity rarity) {
        return rarity == GpPetRarity.UNCOMMON ? GpState.config().uncommonMaxAmplifier
                : rarity == GpPetRarity.RARE ? GpState.config().rareMaxAmplifier : 0;
    }

    /** Tên tiếng Việt của buff (hiển thị GUI + thông báo). */
    public static String vietnameseName(String effectId) {
        return switch (effectId) {
            case "speed" -> "Tăng tốc";
            case "strength" -> "Sát thương";
            case "resistance" -> "Giảm sát thương";
            case "haste" -> "Đào nhanh";
            case "regeneration" -> "Hồi máu";
            case "night_vision" -> "Nhìn đêm";
            default -> effectId;
        };
    }
}
