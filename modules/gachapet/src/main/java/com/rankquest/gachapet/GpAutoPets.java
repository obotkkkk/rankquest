package com.rankquest.gachapet;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>Pet tự sinh từ registry sinh vật Minecraft 1.21.11</b> (không giới hạn danh sách
 * cứng trong code).
 *
 * <p>Quét {@link BuiltInRegistries#ENTITY_TYPE}, loại entity kỹ thuật (item, đạn,
 * orb kinh nghiệm, marker...) theo {@link MobCategory#MISC} + denylist config, rồi
 * đăng ký phần còn lại thành pet theo nhóm:</p>
 * <ul>
 *   <li><b>Nhóm C (boss)</b>: {@code bossEntities} trong config + mặc định
 *       warden/elder_guardian (dragon/wither nằm sẵn trong denylist vì quá mạnh).</li>
 *   <li><b>Nhóm B (quái vật)</b>: {@code monsterEntities} hoặc {@code MobCategory#MONSTER}.</li>
 *   <li><b>Nhóm A (động vật/dân làng/sinh vật thường)</b>: phần còn lại thuộc nhóm
 *       CREATURE/AMBIENT/WATER_*.</li>
 * </ul>
 *
 * <p>Phân loại CÓ THỂ CẤU HÌNH: 3 danh sách trong config ép nhóm theo id entity,
 * không phụ thuộc phân loại vanilla. Pet admin (pets/*.json) và 60 pet mặc định
 * luôn thắng: mob đã có pet thì bộ tự sinh KHÔNG tạo bản thứ hai (không ghi đè,
 * không xoá pet người chơi đã sở hữu).</p>
 *
 * <p>Chỉ số/buff KHÔNG random ở đây - mỗi pet được random MỘT LẦN khi người chơi
 * nhận nó ({@link GpPetRoller}), kết quả lưu DB theo instance.</p>
 */
public final class GpAutoPets {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Tên tiếng Việt cho các mob phổ biến (phần còn fallback tên tiếng Anh đẹp). */
    private static final Map<String, String> VN_NAMES = buildVnNames();

    private GpAutoPets() {
    }

    /** Kết quả 1 lần build. */
    public record BuildResult(int registered, int skippedMobInUse, int skippedDenylist) {
    }

    /**
     * Rebuild toàn bộ pet tự sinh theo config hiện tại. Xoá bản tự sinh cũ trước
     * (pet mặc định + pet admin JSON không bao giờ bị ảnh hưởng).
     */
    public static BuildResult rebuild() {
        GpConfig cfg = GpState.config();
        GpPetRegistry.clearAuto();
        if (!cfg.autoPetsEnabled) {
            return new BuildResult(0, 0, 0);
        }
        List<String> deny = lower(cfg.autoPetDenylist);
        List<String> bosses = lower(cfg.bossEntities);
        List<String> monsters = lower(cfg.monsterEntities);
        List<String> animals = lower(cfg.animalEntities);
        int max = Math.max(0, cfg.autoPetMaxCount);

        int registered = 0;
        int skippedInUse = 0;
        int skippedDeny = 0;

        List<Identifier> ids = new ArrayList<>(BuiltInRegistries.ENTITY_TYPE.keySet());
        for (Identifier id : ids) {
            if (max > 0 && registered >= max) {
                break;
            }
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(id)
                    .map(net.minecraft.core.Holder::value).orElse(null);
            if (type == null) {
                continue;
            }
            String fullId = id.toString();
            String path = id.getPath();

            if (deny.contains(fullId)) {
                skippedDeny++;
                continue;
            }
            MobCategory category = type.getCategory();
            if (category == MobCategory.MISC) {
                // Entity kỹ thuật / không phù hợp làm pet: item, projectile, xp orb,
                // marker, player, lightning, fishing_bobber, area_effect_cloud...
                continue;
            }
            String group = classify(fullId, category, bosses, monsters, animals);
            if (group == null) {
                continue;
            }
            GpPetRarity rarity = switch (group) {
                case "boss" -> GpPetRarity.RARE;
                case "monster" -> GpPetRarity.UNCOMMON;
                default -> GpPetRarity.COMMON;
            };
            String typeId = "auto_" + path;
            String display = VN_NAMES.getOrDefault(path, pretty(path));
            PetDefLocal def = new PetDefLocal(typeId, display, fullId, rarity);
            // Cho phép gacha: mặc định true; pet boss tự sinh vẫn vào pool (trọng số thấp
            // làm nó hiếm thay vì khoá hẳn).
            boolean ok = GpPetRegistry.registerAuto(
                    new GpPetRegistry.PetDef(def.typeId(), def.display(), def.mob(), def.rarity(),
                            Map.of(), null, null),
                    group, true);
            if (ok) {
                registered++;
            } else {
                skippedInUse++;
            }
        }
        LOGGER.info("[GachaPet] pet tu sinh: {} pet moi ({} mob da co pet, {} denylist), tong pet: {}",
                registered, skippedInUse, skippedDeny, GpPetRegistry.count());
        return new BuildResult(registered, skippedInUse, skippedDeny);
    }

    /** Phân loại nhóm theo config trước, phân loại vanilla sau (config luôn thắng). */
    private static String classify(String fullId, MobCategory category,
                                   List<String> bosses, List<String> monsters, List<String> animals) {
        if (bosses.contains(fullId)) {
            return "boss";
        }
        if (monsters.contains(fullId)) {
            return "monster";
        }
        if (animals.contains(fullId)) {
            return "animal";
        }
        return switch (category) {
            case MONSTER -> "monster";
            case CREATURE, AMBIENT, WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE,
                 AXOLOTLS -> "animal";
            default -> null;
        };
    }

    private static List<String> lower(List<String> in) {
        List<String> out = new ArrayList<>();
        if (in != null) {
            for (String s : in) {
                if (s != null && !s.isBlank()) {
                    out.add(s.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** "skeleton_horse" -> "Skeleton Horse". */
    private static String pretty(String path) {
        String[] parts = path.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    private static Map<String, String> buildVnNames() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("pig", "Heo");
        m.put("cow", "Bò");
        m.put("sheep", "Cừu");
        m.put("chicken", "Gà");
        m.put("rabbit", "Thỏ");
        m.put("wolf", "Sói");
        m.put("cat", "Mèo");
        m.put("horse", "Ngựa");
        m.put("donkey", "Lừa");
        m.put("mule", "La");
        m.put("fox", "Cáo");
        m.put("panda", "Gấu Trúc");
        m.put("villager", "Dân Làng");
        m.put("wandering_trader", "Thương Nhân Lưu Động");
        m.put("zombie", "Zombie");
        m.put("skeleton", "Skeleton");
        m.put("creeper", "Creeper");
        m.put("spider", "Nhện");
        m.put("enderman", "Enderman");
        m.put("witch", "Phù Thủy");
        m.put("blaze", "Blaze");
        m.put("slime", "Slime");
        m.put("guardian", "Guardian");
        m.put("warden", "Warden");
        m.put("elder_guardian", "Elder Guardian");
        m.put("bee", "Ong");
        m.put("parrot", "Vẹt");
        m.put("turtle", "Rùa Biển");
        m.put("dolphin", "Cá Heo");
        m.put("squid", "Mực");
        m.put("goat", "Dê");
        m.put("axolotl", "Axolotl");
        m.put("camel", "Lạc Đà");
        m.put("sniffer", "Sniffer");
        m.put("frog", "Ếch");
        m.put("allay", "Allay");
        m.put("iron_golem", "Golem Sắt");
        m.put("snow_golem", "Golem Tuyết");
        m.put("piglin", "Piglin");
        m.put("hoglin", "Hoglin");
        m.put("strider", "Strider");
        m.put("phantom", "Phantom");
        m.put("drowned", "Drowned");
        m.put("husk", "Husk");
        m.put("stray", "Stray");
        m.put("pillager", "Pillager");
        m.put("vindicator", "Vindicator");
        m.put("evoker", "Evoker");
        m.put("ravager", "Ravager");
        m.put("breeze", "Breeze");
        m.put("bogged", "Bogged");
        return m;
    }

    /** record nội bộ tránh trùng tên với GpPetRegistry.PetDef. */
    private record PetDefLocal(String typeId, String display, String mob, GpPetRarity rarity) {
    }
}
