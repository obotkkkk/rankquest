package com.rankquest.gachapet;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Cấu hình gacha: giá rương, tỷ lệ quay, phần thưởng phụ. */
public final class GpConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/gachapet.json";

    public static final GpConfig INSTANCE = new GpConfig();

    /** Phiên bản cấu hình. */
    public int version = 1;

    // ===== Giá rương (Point) =====
    /** Giá mỗi rương: key → số Point (tỷ lệ thuận với rarity). */
    public Map<String, Long> chestPrices = Map.of(
            "1", 500L,   // Rương 1 – thường
            "2", 1500L,  // Rương 2 – trung bình
            "3", 5000L   // Rương 3 – thượng cổ
    );

    // ===== Tỷ lệ nhận trong CS:GO spin (mỗi rương có bảng riêng) =====
    /** Tỷ lệ ra Key Pet / Thẻ Point / Quặng / Rỗng cho mỗi rương. */
    public ChestDropTable dropTables = new ChestDropTable();

    // ===== Threshold sở hữu đầy pool thì chuyển sang màu xanh =====
    /** Số pet tối đa mỗi bậc (20 mặc định). */
    public int maxPerRarity = 20;

    /** ID vật phẩm "quặng" khi quay trúng quặng (danh sách, chọn ngẫu nhiên). */
    public List<String> oreItems = List.of(
            "minecraft:cobblestone",
            "minecraft:iron_ore",
            "minecraft:gold_ore",
            "minecraft:diamond_ore",
            "minecraft:emerald_ore"
    );

    /** Item linh tinh khi quay trúng "rỗng". */
    public List<String> fillerItems = List.of(
            "minecraft:stick",
            "minecraft:string",
            "minecraft:feather",
            "minecraft:bone"
    );

    // ===== Thuế TNCN khi nhận Thẻ Point (phần trăm). =====
    /**税率 điểm từ thẻ point (%), ví dụ 10 = 10%. */
    public double pointCardTaxPercent = 10.0;

    public void normalize() {
        if (chestPrices == null || chestPrices.isEmpty()) {
            chestPrices = Map.of("1", 500L, "2", 1500L, "3", 5000L);
        }
        if (dropTables == null) dropTables = new ChestDropTable();
        dropTables.normalize();
        maxPerRarity = Math.max(1, maxPerRarity);
        pointCardTaxPercent = Math.max(0.0, Math.min(100.0, pointCardTaxPercent));
    }

    public static GpConfig load() {
        INSTANCE.normalize();
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("gachapet");
        } catch (Throwable t) {
            return INSTANCE;
        }
        Path file = dir.resolve("config.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = GpConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[GachaPet] tạo gachapet/config.json mặc định.");
                    }
                }
            }
            if (Files.exists(file)) {
                String raw = Files.readString(file, StandardCharsets.UTF_8);
                GpConfig parsed = GSON.fromJson(raw, GpConfig.class);
                if (parsed != null) {
                    synchronized (INSTANCE) {
                        INSTANCE.merge(parsed);
                    }
                    INSTANCE.normalize();
                    return INSTANCE;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[GachaPet] lỗi đọc config: {}, dùng mặc định.", e.toString());
        }
        return INSTANCE;
    }

    public static boolean reload() {
        try {
            load();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Gộp dữ liệu từ file vào INSTANCE (giữ các field null ở file). */
    private void merge(GpConfig other) {
        if (other.chestPrices != null && !other.chestPrices.isEmpty()) {
            this.chestPrices = other.chestPrices;
        }
        if (other.dropTables != null) {
            if (this.dropTables.wKeyPetDefault == 0) this.dropTables.wKeyPetDefault = other.dropTables.wKeyPetDefault;
            if (this.dropTables.wPointCardDefault == 0) this.dropTables.wPointCardDefault = other.dropTables.wPointCardDefault;
            if (this.dropTables.wOreDefault == 0) this.dropTables.wOreDefault = other.dropTables.wOreDefault;
            if (this.dropTables.wEmptyDefault == 0) this.dropTables.wEmptyDefault = other.dropTables.wEmptyDefault;
        }
        if (other.oreItems != null && !other.oreItems.isEmpty()) {
            this.oreItems = List.copyOf(other.oreItems);
        }
        if (other.fillerItems != null && !other.fillerItems.isEmpty()) {
            this.fillerItems = List.copyOf(other.fillerItems);
        }
        if (other.pointCardTaxPercent > 0) {
            this.pointCardTaxPercent = other.pointCardTaxPercent;
        }
    }

    /** Bảng tỷ lệ drop của một rương cụ thể. */
    public static class ChestDropTable {
        /** Weight mặc định (chung cho cả 3 rương, nếu không chỉ định riêng). */
        public int wKeyPetDefault = 40;
        public int wPointCardDefault = 30;
        public int wOreDefault = 20;
        public int wEmptyDefault = 10;

        /** Bảng trọng weight tùy theo rương (key = "1", "2", "3"). */
        public Map<String, DropWeights> perChest = Map.of();

        public DropWeights forChest(String chestNum) {
            DropWeights cw = perChest.get(chestNum);
            if (cw != null && cw.isFilled()) return cw;
            return new DropWeights(wKeyPetDefault, wPointCardDefault, wOreDefault, wEmptyDefault);
        }

        public void normalize() {
            if (wKeyPetDefault < 0) wKeyPetDefault = 40;
            if (wPointCardDefault < 0) wPointCardDefault = 30;
            if (wOreDefault < 0) wOreDefault = 20;
            if (wEmptyDefault < 0) wEmptyDefault = 10;
            if (perChest == null) perChest = Map.of();
        }
    }

    /** Trọng weight cụ thể cho một rương. */
    public static class DropWeights {
        public int keyPet;
        public int pointCard;
        public int ore;
        public int empty;

        public DropWeights() {}
        public DropWeights(int keyPet, int pointCard, int ore, int empty) {
            this.keyPet = keyPet; this.pointCard = pointCard;
            this.ore = ore; this.empty = empty;
        }

        public int total() { return keyPet + pointCard + ore + empty; }
        public boolean isFilled() { return keyPet > 0 || pointCard > 0 || ore > 0 || empty > 0; }
    }
}
