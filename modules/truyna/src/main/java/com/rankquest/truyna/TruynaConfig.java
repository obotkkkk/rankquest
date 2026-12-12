package com.rankquest.truyna;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;

/**
 * config/rankquest/truyna/truyna.json - cau hinh module truy na (hot-reload qua /rq truyna reload).
 * File mac dinh nam trong jar tai /rankquest/truyna.json.
 */
public final class TruynaConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/truyna.json";

    private static volatile TruynaConfig current;

    public int version = 1;
    public int min_reward = 10000;
    public int max_reward = 20000;
    /** "interval" = dem nguoc 24h tu luc chon; "fixed" = den moc reset_hour:reset_minute. */
    public String reset_mode = "interval";
    public int reset_hour = 0;
    public int reset_minute = 0;
    /** De trong = mui gio he thong. Vi du "Asia/Ho_Chi_Minh". */
    public String timezone = "";
    public boolean exclude_admins = true;
    public boolean avoid_repeat_previous = true;
    public boolean only_online = false;
    public Messages messages = new Messages();

    /** Cau thong bao tieng Viet, co the sua trong file JSON. */
    public static final class Messages {
        public String prefix = "§8[§cTruy Nã§8] §r";
        public String announce = "§c§l⚔ TRUY NÃ §r§f{target} §7đang bị truy nã toàn server với mức thưởng §e{reward} Point§7!";
        public String hint = "§7Gõ §e/truyna §7để xem chi tiết. Phiên này kết thúc sau §e{time}§7.";
        public String join_info = "§7Hiện tại §c{target} §7đang bị truy nã với mức thưởng §e{reward} Point§7. Gõ §e/truyna §7để xem chi tiết.";
        public String target_warning = "§c§l⚠ BẠN ĐANG BỊ TRUY NÃ TOÀN SERVER! §r§7Mức thưởng trên đầu bạn là §e{reward} Point§7. Hãy cẩn thận!";
        public String claimed_broadcast = "§a§l✔ TRUY NÃ THÀNH CÔNG §r§f{killer} §7đã hạ gục §c{victim} §7và nhận thưởng §e{reward} Point§7!";
        public String claimed_killer = "§aBạn đã hạ gục mục tiêu truy nã §f{victim} §avà nhận §e{reward} Point§7!";
        public String expired = "§7Phiên truy nã của §c{target} §7đã kết thúc vì không ai săn được. Đang chờ mục tiêu mới...";
        public String no_target = "§7Hiện chưa có ai bị truy nã. Vui lòng chờ phiên tiếp theo!";
        public String no_candidates = "§cKhông có người chơi hợp lệ nào để bốc thăm truy nã (đã loại bot/admin).";
        public String gui_title = "§c§l✦ TRUY NÃ ✦";
        public String gui_active_name = "§c§l☠ Truy Nã: §f{target}";
        public String gui_waiting_name = "§e§lĐANG CHỜ PHIÊN MỚI";
    }

    public static TruynaConfig get() {
        TruynaConfig cfg = current;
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
    public static synchronized void install(TruynaConfig config) {
        current = config;
    }

    public int minReward() {
        return Math.max(0, Math.min(min_reward, max_reward));
    }

    public int maxReward() {
        return Math.max(minReward(), max_reward);
    }

    public boolean fixedMode() {
        return "fixed".equalsIgnoreCase(reset_mode == null ? "" : reset_mode.trim());
    }

    public ZoneId zone() {
        if (timezone == null || timezone.isBlank()) {
            return ZoneId.systemDefault();
        }
        try {
            return ZoneId.of(timezone.trim());
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] truyna: timezone '{}' khong hop le, dung mui gio he thong", timezone);
            return ZoneId.systemDefault();
        }
    }

    public void normalize() {
        if (min_reward > max_reward) {
            int swap = min_reward;
            min_reward = max_reward;
            max_reward = swap;
        }
        min_reward = Math.max(0, min_reward);
        max_reward = Math.max(min_reward, max_reward);
        reset_hour = Math.max(0, Math.min(23, reset_hour));
        reset_minute = Math.max(0, Math.min(59, reset_minute));
        if (reset_mode == null || reset_mode.isBlank()) {
            reset_mode = "interval";
        }
        if (messages == null) {
            messages = new Messages();
        }
        if (messages.prefix == null) {
            messages.prefix = "";
        }
    }

    private static TruynaConfig load() {
        Path dir;
        try {
            dir = FabricLoader.getInstance().getConfigDir().resolve("rankquest/truyna");
        } catch (Throwable t) {
            return new TruynaConfig(); // khong co game (unit test)
        }
        Path file = dir.resolve("truyna.json");
        try {
            Files.createDirectories(dir);
            if (Files.notExists(file)) {
                try (InputStream in = TruynaConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[RankQuest] tao truyna.json mac dinh: {}", file);
                    }
                }
            }
            if (Files.exists(file)) {
                TruynaConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        TruynaConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    return parsed;
                }
            }
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc truyna.json: {}, dung mac dinh", e.toString());
        }
        TruynaConfig fallback = new TruynaConfig();
        fallback.normalize();
        return fallback;
    }
}
