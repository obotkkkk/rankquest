package com.rankquest.code;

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
 * Config module Code: {@code config/rankquest/code.json}.
 *
 * <p>Cơ chế đã chốt:</p>
 * <ul>
 *   <li>Point thưởng là TỔNG chia đều cho số người nhận, lấy từ VÍ NGƯỜI TẠO CODE
 *       lúc claim (không tạo Point từ hư không; đổi "pointSource": "treasury" nếu muốn).</li>
 *   <li>Item chia đều theo đơn vị (không nhân bản) — tương tự Giveaway.</li>
 *   <li>Mỗi người chơi nhận MỖI mã ĐÚNG 1 LẦN.</li>
 *   <li>Mã lưu DB — không mất khi restart.</li>
 * </ul>
 */
public final class CodeConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/code.json";

    private static volatile CodeConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;
    /** Nguồn Point: "creator" (mặc định) | "treasury". */
    public String pointSource = "creator";

    public static class Messages {
        public String prefix = "§6[CODE] ";
        public String success = "§a✔ Nhận mã §f{code}§a: {prize}";
        public String notFound = "§cMã §f{code} §ckhông tồn tại.";
        public String used = "§cBạn đã nhận mã này rồi!";
        public String limit = "§cMã §f{code} §cđã hết lượt nhận ({claims}/{max}).";
        public String failed = "§cNhận thất bại: §7{error}";
        public String claimedBy = "§7→ {player}";
    }

    public Messages messages = new Messages();

    public static CodeConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = CodeConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[Code] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[Code] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                CodeConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        CodeConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[Code] config loi - dung mac dinh (KHONG ghi de file admin): {}", e.toString());
            }
        }
        CodeConfig fallback = new CodeConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    public static CodeConfig reload() {
        return load();
    }

    public static CodeConfig get() {
        CodeConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("code.json");
    }

    public void normalize() {
        if (!"treasury".equalsIgnoreCase(pointSource)) {
            pointSource = "creator";
        }
        if (messages == null) {
            messages = new Messages();
        }
    }
}
