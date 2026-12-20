package com.rankquest.giveaway;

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
 * Config giveaway: {@code config/rankquest/giveaway.json}.
 *
 * <p><b>Cơ chế đã xác định (chốt với admin):</b></p>
 * <ul>
 *   <li>Point thưởng = TỔNG, chia đều cho người nhận, lấy từ VÍ ADMIN lúc phát
 *       (không tạo Point từ hư không; đổi sang {@code "pointSource": "treasury"}
 *       nếu muốn lấy từ kho server).</li>
 *   <li>Item deposit chia đều theo đơn vị (không nhân bản).</li>
 *   <li>Người chơi tham gia bằng {@code /giveaway join} (broadcast có nút bấm).</li>
 * </ul>
 */
public final class GiveawayConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/giveaway.json";

    private static volatile GiveawayConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;
    /** Thời gian mặc định cho tham gia (giây) nếu admin không nhập. */
    public int defaultDurationSec = 60;
    /** Nguồn Point: "admin" = ví admin (mặc định) | "treasury" = kho server. */
    public String pointSource = "admin";
    /** Số stack item tối đa mỗi giveaway. */
    public int maxItemStacks = 54;

    public static class Messages {
        public String prefix = "§6[GIVEAWAY] ";
        public String started = "§6🎉 GIVEAWAY! §e{creator} §7đang phát §f{prize}§7. Thời gian: §e{time}s§7.";
        public String joinHint = "§e➤ BẤM ĐỂ THAM GIA";
        public String joined = "§a✔ Bạn đã tham gia giveaway! ({count} người tham gia)";
        public String alreadyJoined = "§eBạn đã tham gia rồi.";
        public String notActive = "§7Hiện không có giveaway nào đang chạy.";
        public String endedNoWinner = "§7Giveaway kết thúc - không có ai tham gia, hoàn trả thưởng cho admin.";
        public String winnerBanner = "§6🎉 KẾT QUẢ GIVEAWAY §7({prize}): §f{winners}";
        public String youWon = "§a🎉 CHÚC MỪNG! Bạn TRÚNG giveaway của §f{creator}§a!";
        public String status = "§6Giveaway: §f{prize} §7| Còn §e{time}s §7| Đã tham gia: §f{count}";
    }

    public Messages messages = new Messages();

    public static GiveawayConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = GiveawayConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[Giveaway] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[Giveaway] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                GiveawayConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        GiveawayConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[Giveaway] config loi - dung mac dinh (KHONG ghi de file admin): {}",
                        e.toString());
            }
        }
        GiveawayConfig fallback = new GiveawayConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    public static GiveawayConfig reload() {
        return load();
    }

    public static GiveawayConfig get() {
        GiveawayConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("giveaway.json");
    }

    public void normalize() {
        defaultDurationSec = Math.max(10, Math.min(86_400, defaultDurationSec));
        maxItemStacks = Math.max(1, Math.min(108, maxItemStacks));
        if (!"treasury".equalsIgnoreCase(pointSource)) {
            pointSource = "admin";
        }
        if (messages == null) {
            messages = new Messages();
        }
    }
}
