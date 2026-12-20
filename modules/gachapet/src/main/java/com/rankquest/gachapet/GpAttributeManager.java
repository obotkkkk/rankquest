package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;

/**
 * Áp chỉ số random của pet (lưu theo instance trong {@code Pet.attributes}) lên
 * <b>CHỦ NHÂN</b> bằng AttributeModifier vanilla 1.21.11.
 *
 * <p>Nguyên tắc an toàn (SPEC Pet v3):</p>
 * <ul>
 *   <li>Modifier là <b>transient</b> - không lưu vào world, luôn được tái áp bởi hook
 *       sync (join/respawn/đổi dimension/equip) nên không cộng dồn qua relog.</li>
 *   <li>Identifier modifier đạo hàm ổn định từ petId + tên stat: cùng pet luôn cùng id
 *       nên {@code addOrUpdateTransientModifier} là THAY THẾ (idempotent), không cộng dồn.</li>
 *   <li>Chỉ gỡ đúng modifier có Identifier của mình - không đụng modifier của trang bị,
 *       beacon, hay hệ thống khác.</li>
 *   <li>Chỉ áp khi pet đang equipped; tháo pet = gỡ hết modifier của pet đó.</li>
 * </ul>
 */
public final class GpAttributeManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private GpAttributeManager() {
    }

    /** Identifier modifier ổn định cho 1 pet + 1 stat (thay UUID - API 1.21.11 dùng Identifier). */
    static Identifier modifierId(String petId, String statKey) {
        String path = (petId + "/" + statKey).toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9/._-]", "_");
        return Identifier.fromNamespaceAndPath("rankquest", path);
    }

    /** Áp (idempotent) toàn bộ stat.* của 1 pet instance lên player. */
    public static void apply(ServerPlayer player, Pet pet) {
        if (player == null || pet == null) {
            return;
        }
        try {
            Map<String, String> attrs = pet.attributes();
            // v3.1 FIX "pet cũ mở bị quá mạnh": CLAMP theo trần nhóm HIỆN TẠI trong config
            // (group lấy từ attribute của pet) — pet cũ roll vượt trần tự bị nerf về mức
            // cân bằng mới, không cần đụng DB, không random lại.
            GpConfig.GroupBalance g = GpState.config().group(
                    attrs.getOrDefault(GpPetRoller.KEY_GROUP, "animal"));
            upsert(player, pet.petId(), Attributes.MAX_HEALTH,
                    attrs.get(GpPetRoller.STAT_MAX_HEALTH), AttributeModifier.Operation.ADD_VALUE,
                    1.0, g.maxHealthMax);
            upsert(player, pet.petId(), Attributes.ATTACK_DAMAGE,
                    attrs.get(GpPetRoller.STAT_ATTACK_DAMAGE), AttributeModifier.Operation.ADD_VALUE,
                    1.0, g.attackDamageMax);
            upsert(player, pet.petId(), Attributes.ARMOR,
                    attrs.get(GpPetRoller.STAT_ARMOR), AttributeModifier.Operation.ADD_VALUE,
                    1.0, g.armorMax);
            upsert(player, pet.petId(), Attributes.MOVEMENT_SPEED,
                    attrs.get(GpPetRoller.STAT_MOVE_SPEED), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
                    100.0, g.moveSpeedPercentMax);
            upsert(player, pet.petId(), Attributes.ATTACK_SPEED,
                    attrs.get(GpPetRoller.STAT_ATTACK_SPEED), AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
                    100.0, g.attackSpeedPercentMax);
        } catch (RuntimeException e) {
            LOGGER.warn("[GachaPet] áp attribute pet lỗi: {}", e.toString());
        }
    }

    /** Gỡ toàn bộ modifier của 1 pet (tháo pet / đổi pet). */
    public static void clear(ServerPlayer player, String petId) {
        if (player == null || petId == null) {
            return;
        }
        clearOne(player, Attributes.MAX_HEALTH, petId, GpPetRoller.STAT_MAX_HEALTH);
        clearOne(player, Attributes.ATTACK_DAMAGE, petId, GpPetRoller.STAT_ATTACK_DAMAGE);
        clearOne(player, Attributes.ARMOR, petId, GpPetRoller.STAT_ARMOR);
        clearOne(player, Attributes.MOVEMENT_SPEED, petId, GpPetRoller.STAT_MOVE_SPEED);
        clearOne(player, Attributes.ATTACK_SPEED, petId, GpPetRoller.STAT_ATTACK_SPEED);
    }

    private static void upsert(ServerPlayer player, String petId,
                               net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                               String rawValue, AttributeModifier.Operation op, double divisor,
                               double cap) {
        double value = parseValue(rawValue, divisor, cap);
        Identifier id = modifierId(petId, statKeyOf(attribute));
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        instance.removeModifier(id);
        if (value != 0) {
            instance.addTransientModifier(new AttributeModifier(id, value, op));
        }
    }

    /** Key stat tương ứng 1 attribute (để Identifier tách bạch giữa các stat). */
    private static String statKeyOf(net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute) {
        if (attribute == Attributes.MAX_HEALTH) {
            return GpPetRoller.STAT_MAX_HEALTH;
        }
        if (attribute == Attributes.ATTACK_DAMAGE) {
            return GpPetRoller.STAT_ATTACK_DAMAGE;
        }
        if (attribute == Attributes.ARMOR) {
            return GpPetRoller.STAT_ARMOR;
        }
        if (attribute == Attributes.MOVEMENT_SPEED) {
            return GpPetRoller.STAT_MOVE_SPEED;
        }
        if (attribute == Attributes.ATTACK_SPEED) {
            return GpPetRoller.STAT_ATTACK_SPEED;
        }
        return attribute.toString();
    }

    private static void clearOne(ServerPlayer player,
                                 net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
                                 String petId, String statKey) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null) {
            return;
        }
        instance.removeModifier(modifierId(petId, statKey));
    }

    /** Parse giá trị: percent key lưu "8" (=8%) -> 0.08 khi divisor=100; additive giữ nguyên.
     *  v3.1: giá trị CUỐI bị clamp theo TRẦN NHÓM config (cap) — pet cũ thừa trần tự nerf. */
    private static double parseValue(String raw, double divisor, double cap) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return 0;
            }
            v = Math.max(0, v);
            // Trần theo nhóm (cap giữ đơn vị gốc: additive = điểm, percent = %)
            double capValue = divisor > 1.0 ? Math.max(0, cap) / divisor : Math.max(0, cap);
            v = Math.min(v, capValue);
            // Trần an toàn tuyệt đối (phòng config sai)
            double hardCap = divisor > 1.0 ? 1.0 : 40.0;
            return Math.min(v, hardCap);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Pet đang equipped (từ cache) - dùng cho sync. */
    public static Pet equippedPetOf(UUID playerId) {
        if (!RankQuestAPI.isServiceReady()) {
            return null;
        }
        Pet pet = GpOwnership.activePet(playerId);
        return pet != null && GpOwnership.isEquippedPet(pet) ? pet : null;
    }
}
