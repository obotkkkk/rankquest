package com.rankquest.bothi;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Config bố thí: {@code config/rankquest/bothi.json}.
 *
 * <p>Các số trong spec là VÍ DỤ - server cân bằng lại theo nền kinh tế Point hiện tại.
 * File hỏng -> giữ mặc định, không crash, không ghi đè file admin.</p>
 */
public final class BoThiConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/bothi.json";

    private static volatile BoThiConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;

    /** Số Point tối thiểu mỗi lần bố thí. */
    public long minPoint = 100;
    /** Số Point tối đa mỗi lần bố thí (0 = không giới hạn). */
    public long maxPoint = 0;
    /** Cooldown giữa 2 lần bố thí của cùng người chơi (giây). */
    public int cooldownSeconds = 10;
    /** Chỉ broadcast khi bố thí >= số Point này (0 = luôn broadcast khi bật). */
    public long broadcastMinPoint = 1000;
    /** Bật/tắt thông báo toàn server khi bố thí thành công. */
    public boolean broadcastEnabled = true;
    /** Cooldown broadcast toàn server (giây) - tránh spam chat. */
    public int broadcastCooldownSeconds = 30;
    /** Mẫu thông báo: {giver} {receiver} {point} {color}. */
    public String broadcastTemplate = "§6[BỐ THÍ] §e{giver} §ađã bố thí §6{point} Point §acho §e{receiver}!";
    /** Chỉ bố thí cho người đang online (mặc định đúng spec). */
    public boolean requireOnline = true;

    public static class Messages {
        public String prefix = "§6[BỐ THÍ] ";
        public String success = "§aĐã bố thí §e{point} Point §acho §f{receiver}§a.";
        public String received = "§a{giver} §ađã bố thí cho bạn §e{point} Point§a!";
        public String failed = "§cKhông bố thí được: §7{error}";
        public String self = "§cKhông thể bố thí cho chính mình.";
        public String offline = "§cNgười chơi §e{receiver} §ckhông online.";
        public String bot = "§cKhông thể bố thí cho bot.";
        public String badAmount = "§cSố Point không hợp lệ! Ví dụ: /bothi Steve 5000 (hoặc 5k)";
        public String tooSmall = "§cTối thiểu §e{min} Point§c mỗi lần bố thí.";
        public String tooBig = "§cTối đa §e{max} Point§c mỗi lần bố thí.";
        public String cooldown = "§cBố thí quá nhanh - chờ §e{seconds}s§c nữa.";
    }

    public Messages messages = new Messages();

    public static BoThiConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = BoThiConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[BoThi] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[BoThi] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                BoThiConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        BoThiConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[BoThi] config loi - dung mac dinh (KHONG ghi de file admin): {}",
                        e.toString());
            }
        }
        BoThiConfig fallback = new BoThiConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    public static BoThiConfig reload() {
        return load();
    }

    public static BoThiConfig get() {
        BoThiConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("bothi.json");
    }

    public void normalize() {
        minPoint = Math.max(1, minPoint);
        maxPoint = Math.max(0, maxPoint);
        cooldownSeconds = Math.max(0, cooldownSeconds);
        broadcastCooldownSeconds = Math.max(0, broadcastCooldownSeconds);
        broadcastMinPoint = Math.max(0, broadcastMinPoint);
        if (messages == null) {
            messages = new Messages();
        }
        if (broadcastTemplate == null || broadcastTemplate.isBlank()) {
            broadcastTemplate = "§6[BỐ THÍ] §e{giver} §ađã bố thí §6{point} Point §acho §e{receiver}!";
        }
    }

    /** Điểm hợp lệ theo config (min/max, > 0, đúng định dạng đã parse). */
    public String validateAmount(long amount) {
        if (amount <= 0) {
            return messages.badAmount;
        }
        if (amount < minPoint) {
            return tooSmall(amount);
        }
        if (maxPoint > 0 && amount > maxPoint) {
            return messages.tooBig.replace("{max}", Long.toString(maxPoint));
        }
        return null;
    }

    private String tooSmall(long amount) {
        return messages.tooSmall
                .replace("{min}", Long.toString(minPoint))
                .replace("{amount}", Long.toString(amount));
    }
}
