package com.rankquest.veso;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;

/**
 * config/rankquest/veso/veso.json - cau hinh module ve so (hot-reload qua /rq veso reload).
 * File mac dinh nam trong jar tai /rankquest/veso.json.
 */
public final class VesoConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/veso.json";

    private static volatile VesoConfig current;

    public int version = 1;
    /** Gia 1 ve (Point). */
    public long ticket_price = 20;
    /** Mui gio tinh ngay va moc 00:00. */
    public String timezone = "Asia/Ho_Chi_Minh";
    /** Kiem tra va xoa ve het han khi nguoi choi vao server. */
    public boolean purge_expired_on_join = true;
    /** Thuong theo so o trung (0..7), o cuoi la 7/7. */
    public long[] rewards = VesoMath.DEFAULT_REWARDS.clone();
    public Messages messages = new Messages();

    /** Cau thong bao tieng Viet, sua duoc trong file JSON. */
    public static final class Messages {
        public String prefix = "§8[§dVé Số§8] §r";
        public String purchase_title = "§d§l✦ MUA VÉ SỐ ✦";
        public String scratch_title = "§d§l✦ CÀO VÉ SỐ ✦";
        public String buy_button = "§a§lMua 1 vé §7- §e{price} Point";
        public String buy_lore = "§7Mỗi vé có 7 ô ẩn và được đối chiếu với 7 vật phẩm mục tiêu của hôm nay.";
        public String bought = "§a✔ Đã mua 1 vé số §7-§e {price} Point§a. Chuột phải vào vé để cào!";
        public String no_points = "§cBạn không đủ Point để mua vé ({price} Point).";
        public String inventory_full = "§cTúi đồ đã đầy, hãy dọn chỗ trống rồi mua lại vé.";
        public String expired = "§eVé số của bạn đã hết hạn lúc §c00:00§e và đã bị huỷ.";
        public String expired_other = "§7Đã huỷ §e{count} §7vé số hết hạn (00:00).";
        public String not_revealed = "§7Ô này đã được cào.";
        public String revealed = "§aBạn cào ra: §e{item}";
        public String match = "§a✔ Trùng khớp với mục tiêu!";
        public String no_match = "§8Không trùng mục tiêu.";
        public String claim_button = "§6§lMở hết & Nhận thưởng";
        public String claim_lore = "§7Cào nốt các ô còn lại và nhận thưởng ngay.";
        public String claim_zero = "§7Vé không trùng mục tiêu nào, không có thưởng.";
        public String claim_win = "§a§l✔ {matches}/7 trùng khớp! §r§aBạn nhận §e{reward} Point§a.";
        public String already_claimed = "§eVé này đã được nhận thưởng rồi.";
        public String not_owner = "§cĐây không phải vé số của bạn.";
        public String not_found = "§cKhông tìm thấy vé số này trên hệ thống.";
        public String new_day = "§d§l✦ VÉ SỐ §r§7- mục tiêu mới của ngày §f{day}§7 đã được tạo. Mua vé tại §e/veso§7!";
        public String target_row = "§d§lDãy mục tiêu hôm nay §7({day})";
        public String ticket_lore_date = "§7Ngày phát hành: §f{day}";
        public String ticket_lore_expiry = "§7Hết hạn: §c00:00 {day}";
        public String scratch_lore = "§7Click để cào";
        public String revealed_lore = "§7Đã cào";
    }

    public static VesoConfig get() {
        VesoConfig cfg = current;
        if (cfg == null) {
            cfg = load();
            current = cfg;
        }
        return cfg;
    }

    public static synchronized void reload() {
        current = load();
    }

    /** Dung trong test: thay config ma khong doc file. */
    public static synchronized void install(VesoConfig config) {
        current = config;
    }

    public static synchronized void reset() {
        current = null;
    }

    public BigDecimal price() {
        return BigDecimal.valueOf(Math.max(0L, ticket_price));
    }

    public long rewardFor(int matches) {
        return VesoMath.reward(rewards, matches);
    }

    public ZoneId zone() {
        if (timezone == null || timezone.isBlank()) {
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] veso: timezone '{}' khong hop le, dung Asia/Ho_Chi_Minh", timezone);
            return ZoneId.of("Asia/Ho_Chi_Minh");
        }
    }

    public void normalize() {
        ticket_price = Math.max(0L, ticket_price);
        if (timezone == null || timezone.isBlank()) {
            timezone = "Asia/Ho_Chi_Minh";
        }
        long[] fixed = new long[VesoItems.SLOTS + 1];
        for (int i = 0; i < fixed.length; i++) {
            long value = (rewards != null && i < rewards.length) ? rewards[i] : VesoMath.DEFAULT_REWARDS[i];
            fixed[i] = Math.max(0L, Math.min(value, VesoMath.MAX_REWARD));
        }
        fixed[fixed.length - 1] = Math.min(fixed[fixed.length - 1], VesoMath.MAX_REWARD);
        rewards = fixed;
        if (messages == null) {
            messages = new Messages();
        }
        if (messages.prefix == null) {
            messages.prefix = "";
        }
    }

    private static VesoConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest/veso");
        } catch (Throwable t) {
            VesoConfig fallback = new VesoConfig();
            fallback.normalize();
            return fallback; // khong co game (unit test)
        }
        Path file = dir.resolve("veso.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = VesoConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[RankQuest] tao veso.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                VesoConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        VesoConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc veso.json: {}, dung mac dinh", e.toString());
        }
        VesoConfig fallback = new VesoConfig();
        fallback.normalize();
        return fallback;
    }
}
