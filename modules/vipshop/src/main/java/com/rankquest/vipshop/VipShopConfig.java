package com.rankquest.vipshop;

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

/**
 * Config Shop VIP: {@code config/rankquest/vipshop.json}.
 *
 * <p>Admin THÊM SẢN PHẨM BẰNG JSON - không cần sửa code:</p>
 *
 * <pre>
 * {
 *   "enabled": true,
 *   "currency": "POINT",
 *   "items": [
 *     {
 *       "id": "pet_name_change_card",
 *       "enabled": true,
 *       "specialItem": "pet_name_card",
 *       "item": "minecraft:name_tag",
 *       "displayName": "&6&lThẻ Đổi Tên Pet",
 *       "lore": ["&7Dùng để đổi tên Pet của bạn.", "&eShift + Chuột phải vào Pet đang triệu hồi."],
 *       "price": 1000,
 *       "maxPurchase": 0
 *     }
 *   ]
 * }
 * </pre>
 *
 * <p>{@code specialItem} = item đặc biệt do mod cấp (hiện tại: {@code pet_name_card});
 * không khai báo thì dùng {@code item} vanilla bình thường. {@code maxPurchase: 0}
 * = không giới hạn số lần mua. File hỏng -> giữ giá trị hợp lệ gần nhất, không crash,
 * không ghi đè file admin.</p>
 */
public final class VipShopConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/vipshop.json";

    /** File trên disk (được tạo từ resource nếu chưa có - không ghi đè file admin). */
    private static volatile VipShopConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;
    /** Chỉ hỗ trợ POINT (EconomyCoreApi) - không tạo currency mới. */
    public String currency = "POINT";
    public List<VipItem> items = new ArrayList<>();

    /** 1 sản phẩm trong Shop VIP. */
    public static final class VipItem {
        public String id;
        public boolean enabled = true;
        /** Item đặc biệt do mod cấp: "pet_name_card". Ưu tiên hơn "item". */
        public String specialItem;
        /** Item vanilla khi không dùng specialItem (vd minecraft:name_tag). */
        public String item = "minecraft:name_tag";
        /** Tên hiển thị - hỗ trợ mã màu & + hex &#RRGGBB. */
        public String displayName = "Vật phẩm VIP";
        public List<String> lore = new ArrayList<>();
        /** Giá Point (>= 1). */
        public long price = 1000;
        /** 0 = mua không giới hạn; >0 = giới hạn số lần mua MỖI NGƯỜI CHƠI. */
        public int maxPurchase = 0;
    }

    /** Nạp config từ disk (tạo mặc định nếu thiếu); file hỏng -> mặc định + cảnh báo. */
    public static VipShopConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = VipShopConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[VipShop] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[VipShop] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                VipShopConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        VipShopConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[VipShop] config loi - dung config mac dinh (KHONG ghi de file admin): {}",
                        e.toString());
            }
        }
        VipShopConfig fallback = new VipShopConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    /** Reload từ disk (admin). */
    public static VipShopConfig reload() {
        return load();
    }

    public static VipShopConfig get() {
        VipShopConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("vipshop.json");
    }

    /** Chuẩn hoá giá trị rác - không crash, không giá âm. */
    public void normalize() {
        if (items == null) {
            items = new ArrayList<>();
        }
        if (!"POINT".equalsIgnoreCase(currency)) {
            currency = "POINT"; // chỉ POINT (EconomyCoreApi)
        }
        List<VipItem> clean = new ArrayList<>();
        for (VipItem item : items) {
            if (item == null || item.id == null || item.id.isBlank()) {
                continue; // thiếu id -> bỏ, cảnh báo khi load
            }
            if (!item.enabled) {
                continue;
            }
            item.price = Math.max(1, item.price);
            item.maxPurchase = Math.max(0, item.maxPurchase);
            if (item.specialItem == null && (item.item == null || item.item.isBlank())) {
                item.item = "minecraft:name_tag";
            }
            if (item.displayName == null || item.displayName.isBlank()) {
                item.displayName = item.id;
            }
            if (item.lore == null) {
                item.lore = new ArrayList<>();
            }
            clean.add(item);
        }
        items = clean;
    }

    /** Tìm sản phẩm theo id. */
    public VipItem itemById(String id) {
        if (id == null) {
            return null;
        }
        for (VipItem item : items) {
            if (id.equals(item.id)) {
                return item;
            }
        }
        return null;
    }
}
