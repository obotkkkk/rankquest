package com.rankquest.antrom;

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
 * Config ăn trộm: {@code config/rankquest/antrom.json}.
 * Các số là VÍ DỤ - cân bằng theo nền kinh tế Point hiện tại.
 * File hỏng -> mặc định, không crash, không ghi đè file admin.
 */
public final class AnTromConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/antrom.json";

    private static volatile AnTromConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;
    /** Khoảng cách tối đa tới mục tiêu (block). */
    public double maxDistance = 5.0;
    /** Xác suất thành công (%) - MẶC ĐỊNH THẤP: thất bại là chủ đạo (yêu cầu).
     *  10 = 90% thất bại. Có thể tăng/giảm trong config. */
    public double successChance = 10.0;
    /** Móc tối thiểu mỗi lần thành công. */
    public long minSteal = 100;
    /** Móc tối đa mỗi lần thành công. */
    public long maxSteal = 1000;
    /** Cooldown giữa 2 lần (giây). */
    public int cooldownSeconds = 300;
    /** Giới hạn số lần mỗi ngày. */
    public int dailyLimit = 10;
    public boolean notifyTarget = true;
    public boolean notifyThief = true;
    /** v2: THẤT BẠI -> thông báo TOÀN SERVER (kẻ trộm bị nới nhá). */
    public boolean failBroadcastEnabled = true;
    /** Cooldown broadcast thất bại (giây) - tránh spam chat khi cả server trộm liên tục. */
    public int failBroadcastCooldownSeconds = 10;
    /** Mẫu broadcast thất bại: {thief} {target}. */
    public String failBroadcastTemplate = "§c[ĂN TRỘM] §f{thief} §7đã cố móc Point của §f{target} §7và BỊ PHÁT HIỆN!";
    /** Dimension bị cấm (vd ["minecraft:the_nether"]). */
    public List<String> bannedWorlds = new ArrayList<>();
    /** Cấm móc từ bot. */
    public boolean excludeBots = true;

    public static class Messages {
        public String prefix = "§c[ĂN TRỘM] ";
        public String success = "§a§lTRỘM THÀNH CÔNG! §aBạn móc được §e{point} Point §atừ §f{target}§a!";
        public String fail = "§cBị phát hiện! Bạn không móc được Point nào từ §f{target}§c.";
        public String targetAlert = "§c⚠ §f{thief} §7đã cố móc Point của bạn và bị phát hiện!";
        public String targetStolen = "§c⚠ §f{thief} §7đã móc của bạn §e{point} Point§7!";
        public String noTarget = "§7Không có ai trong tầm §e{distance} §7block để móc.";
        public String cooldown = "§cCòn §e{seconds}s §cqua mới được trộm tiếp.";
        public String dailyLimit = "§cBạn đã trộm đủ §e{limit} §clần hôm nay. Mai quay lại nhé!";
        public String bannedWorld = "§cKhông thể trộm ở dimension này.";
        public String notEnoughTarget = "§7§o{target} nghèo quá, chẳng móc được gì...";
    }

    public Messages messages = new Messages();

    public static AnTromConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = AnTromConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[AnTrom] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[AnTrom] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                AnTromConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        AnTromConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[AnTrom] config loi - dung mac dinh (KHONG ghi de file admin): {}",
                        e.toString());
            }
        }
        AnTromConfig fallback = new AnTromConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    public static AnTromConfig reload() {
        return load();
    }

    public static AnTromConfig get() {
        AnTromConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("antrom.json");
    }

    public void normalize() {
        maxDistance = sane(maxDistance, 1.0, 128.0);
        successChance = sane(successChance, 0.0, 100.0);
        minSteal = Math.max(1, minSteal);
        maxSteal = Math.max(minSteal, maxSteal);
        cooldownSeconds = Math.max(0, cooldownSeconds);
        dailyLimit = Math.max(0, dailyLimit);
        if (messages == null) {
            messages = new Messages();
        }
        if (bannedWorlds == null) {
            bannedWorlds = new ArrayList<>();
        }
        failBroadcastCooldownSeconds = Math.max(0, failBroadcastCooldownSeconds);
        if (failBroadcastTemplate == null || failBroadcastTemplate.isBlank()) {
            failBroadcastTemplate = "§c[ĂN TRỘM] §f{thief} §7đã cố móc Point của §f{target} §7và BỊ PHÁT HIỆN!";
        }
    }

    private static double sane(double v, double lo, double hi) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return lo;
        }
        return Math.max(lo, Math.min(hi, v));
    }
}
