package com.rankquest.quest;

import java.util.HashMap;
import java.util.Map;

/** Ten tieng Viet cho block / entity / item dung trong nhiem vu. */
public final class QuestText {

    private static final Map<String, String> NAMES = new HashMap<>();

    static {
        // ---- block: khoang san ----
        NAMES.put("stone", "Đá");
        NAMES.put("deepslate", "Đá sâu");
        NAMES.put("cobblestone", "Đá cuội");
        NAMES.put("coal_ore", "Quặng than");
        NAMES.put("deepslate_coal_ore", "Quặng than đá sâu");
        NAMES.put("iron_ore", "Quặng sắt");
        NAMES.put("deepslate_iron_ore", "Quặng sắt đá sâu");
        NAMES.put("copper_ore", "Quặng đồng");
        NAMES.put("deepslate_copper_ore", "Quặng đồng đá sâu");
        NAMES.put("gold_ore", "Quặng vàng");
        NAMES.put("deepslate_gold_ore", "Quặng vàng đá sâu");
        NAMES.put("redstone_ore", "Quặng đá đỏ");
        NAMES.put("deepslate_redstone_ore", "Quặng đá đỏ sâu");
        NAMES.put("lapis_ore", "Quặng lapis");
        NAMES.put("deepslate_lapis_ore", "Quặng lapis đá sâu");
        NAMES.put("diamond_ore", "Quặng kim cương");
        NAMES.put("deepslate_diamond_ore", "Quặng kim cương đá sâu");
        NAMES.put("emerald_ore", "Quặng ngọc lục bảo");
        NAMES.put("deepslate_emerald_ore", "Quặng ngọc lục bảo đá sâu");
        NAMES.put("nether_quartz_ore", "Quặng thạch anh Nether");
        NAMES.put("nether_gold_ore", "Quặng vàng Nether");
        NAMES.put("ancient_debris", "Mảnh vụn cổ đại");
        NAMES.put("oak_log", "Gỗ sồi");
        NAMES.put("spruce_log", "Gỗ vân sam");
        NAMES.put("birch_log", "Gỗ bạch dương");
        NAMES.put("jungle_log", "Gỗ rừng nhiệt đới");
        NAMES.put("acacia_log", "Gỗ keo");
        NAMES.put("dark_oak_log", "Gỗ sồi sẫm");

        // ---- quai ----
        NAMES.put("zombie", "Thây ma");
        NAMES.put("skeleton", "Bộ xương");
        NAMES.put("creeper", "Creeper");
        NAMES.put("spider", "Nhện");
        NAMES.put("cave_spider", "Nhện hang");
        NAMES.put("enderman", "Enderman");
        NAMES.put("witch", "Phù thuỷ");
        NAMES.put("slime", "Slime");
        NAMES.put("magma_cube", "Khối magma");
        NAMES.put("blaze", "Blaze");
        NAMES.put("piglin", "Piglin");
        NAMES.put("zombified_piglin", "Piglin thây ma");
        NAMES.put("husk", "Xác khô");
        NAMES.put("drowned", "Xác chết đuối");
        NAMES.put("phantom", "Bóng ma");
        NAMES.put("pillager", "Cướp bóc");
        NAMES.put("vindicator", "Kẻ báo thù");
        NAMES.put("wither_skeleton", "Bộ xương khô héo");
        NAMES.put("guardian", "Người canh gác");
        NAMES.put("hoglin", "Hoglin");
        NAMES.put("elder_guardian", "Người canh gác cổ");
        NAMES.put("shulker", "Shulker");
        NAMES.put("ghast", "Ghast");

        // ---- nong san ----
        NAMES.put("wheat", "Lúa mì");
        NAMES.put("carrots", "Cà rốt");
        NAMES.put("potatoes", "Khoai tây");
        NAMES.put("beetroots", "Củ cải đường");
        NAMES.put("melon", "Dưa hấu");
        NAMES.put("pumpkin", "Bí ngô");
        NAMES.put("sugar_cane", "Mía");
        NAMES.put("nether_wart", "Bọt Nether");
        NAMES.put("cocoa", "Ca cao");
        NAMES.put("sweet_berry_bush", "Bụi quả ngọt");
        NAMES.put("brown_mushroom", "Nấm nâu");
        NAMES.put("red_mushroom", "Nấm đỏ");
        NAMES.put("bamboo", "Tre");
        NAMES.put("kelp_plant", "Tảo bẹ");
        NAMES.put("cactus", "Xương rồng");
        NAMES.put("sea_pickle", "Dưa biển");
        NAMES.put("torchflower_crop", "Cây hoa đuốc");
        NAMES.put("pitcher_crop", "Cây bình");
        NAMES.put("chorus_flower", "Hoa chorus");
        NAMES.put("crimson_stem", "Thân cây đỏ thắm");
    }

    private QuestText() {
    }

    /** Tra ten tieng Viet; khong co thi doi "_" thanh " ". */
    public static String of(String target) {
        if (target == null || target.isBlank()) {
            return "";
        }
        String id = target.contains(":") ? target.substring(target.indexOf(':') + 1) : target;
        String vn = NAMES.get(id);
        if (vn != null) {
            return vn;
        }
        String pretty = id.replace('_', ' ');
        if (pretty.isEmpty()) {
            return pretty;
        }
        return Character.toUpperCase(pretty.charAt(0)) + pretty.substring(1);
    }
}
