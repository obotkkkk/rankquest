package com.rankquest.anxin;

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
 * Config ăn xin: {@code config/rankquest/anxin.json}.
 *
 * <p><b>QUAN TRỌNG (theo spec):</b> {@code /anxin} hiện tại CHỈ gửi thông báo xin Point
 * tới người chơi trong phạm vi - KHÔNG tự tạo Point, KHÔNG tự chuyển tiền. Cơ chế
 * "người chơi khác quyên góp thế nào" (vd: thả item, bấm GUI quyên góp, /bothi thẳng)
 * cần admin chốt rồi mới bổ sung - xem help của module để biết hướng dẫn hiện tại.</p>
 */
public final class AnXinConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String RESOURCE = "/rankquest/anxin.json";

    private static volatile AnXinConfig loaded = null;

    public int version = 1;
    public boolean enabled = true;
    /** Bán kính gửi thông báo (block). 0 = toàn server. */
    public double notifyRadius = 16.0;
    /** Cooldown giữa 2 lần xin của cùng người chơi (giây). */
    public int cooldownSeconds = 120;
    /** Giới hạn số lần xin mỗi ngày. */
    public int dailyLimit = 20;
    /** v2 (chốt 1C): người xin "đang ăn xin" trong bao lâu sau /anxin (giây) - thời gian
     *  mà người khác có thể cúi + chuột phải để cho nhanh. */
    public int begActiveSeconds = 60;
    /** v2 (chốt 1C): các mệnh giá cho nhanh trong GUI (Point). */
    public List<Long> donatePresets = new ArrayList<>(List.of(1000L, 5000L, 10000L));
    /** Bật/tắt âm thanh khi xin. */
    public boolean soundEnabled = true;

    public static class Messages {
        public String prefix = "§e[ĂN XIN] ";
        /** Thông báo tới người chơi lân cận: {player}. */
        public String beg = "§e🙏 §f{player} §7đang ăn xin Point gần đây. Muốn cho thì dùng §f/bothi {player} <point>§7!";
        /** Thông báo cho chính người xin. */
        public String sent = "§eĐã kêu xin trong bán kính §f{radius} §7block - chờ người tốt bụng nhé!";
        public String cooldown = "§cXin quá nhanh - chờ §e{seconds}s§c nữa.";
        public String dailyLimit = "§cBạn đã xin đủ §e{limit} §clần hôm nay.";
        public String disabled = "§cĂn xin đang bị tắt trên server này.";
        // v2 (chốt 1C) - cho nhanh
        public String donateSuccess = "§a✔ Đã bố thí §e{point} Point §acho §f{player}§a.";
        public String donateReceived = "§a{giver} §ađã bố thí cho bạn §e{point} Point§a! Chúc bạn may mắn!";
        public String donateFailed = "§cKhông cho được: §7{error}";
        public String donateTitle = "§e✦ BỐ THÍ CHO {player} ✦";
    }

    public Messages messages = new Messages();

    public static AnXinConfig load() {
        Path file = configPath();
        try {
            Files.createDirectories(file.getParent());
            if (Files.notExists(file)) {
                try (InputStream in = AnXinConfig.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) {
                        Files.write(file, in.readAllBytes());
                        LOGGER.info("[AnXin] tao config mac dinh: {}", file);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("[AnXin] khong tao duoc config mac dinh: {}", e.toString());
        }
        if (Files.exists(file)) {
            try {
                AnXinConfig parsed = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        AnXinConfig.class);
                if (parsed != null) {
                    parsed.normalize();
                    loaded = parsed;
                    return parsed;
                }
            } catch (Exception e) {
                LOGGER.error("[AnXin] config loi - dung mac dinh (KHONG ghi de file admin): {}",
                        e.toString());
            }
        }
        AnXinConfig fallback = new AnXinConfig();
        fallback.normalize();
        loaded = fallback;
        return fallback;
    }

    public static AnXinConfig reload() {
        return load();
    }

    public static AnXinConfig get() {
        AnXinConfig cfg = loaded;
        return cfg == null ? load() : cfg;
    }

    public static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("rankquest").resolve("anxin.json");
    }

    public void normalize() {
        notifyRadius = sane(notifyRadius, 0.0, 256.0);
        cooldownSeconds = Math.max(0, cooldownSeconds);
        dailyLimit = Math.max(0, dailyLimit);
        begActiveSeconds = Math.max(5, begActiveSeconds);
        if (donatePresets == null || donatePresets.isEmpty()) {
            donatePresets = new ArrayList<>(List.of(1000L, 5000L, 10000L));
        }
        List<Long> cleanPresets = new ArrayList<>();
        for (Long preset : donatePresets) {
            if (preset != null && preset > 0 && !cleanPresets.contains(preset)) {
                cleanPresets.add(preset);
            }
        }
        donatePresets = cleanPresets;
        if (messages == null) {
            messages = new Messages();
        }
    }

    private static double sane(double v, double lo, double hi) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return lo;
        }
        return Math.max(lo, Math.min(hi, v));
    }
}
