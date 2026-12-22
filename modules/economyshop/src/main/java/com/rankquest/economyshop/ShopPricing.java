package com.rankquest.economyshop;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Giá ĐỘNG cho shop (yêu cầu: mua nhiều -> giá tăng; bán nhiều -> giá giảm;
 * sau 1 thời gian hồi về giá gốc TỪ TỪ).
 *
 * <ul>
 *   <li>Mỗi item có "cung cầu" {@code demand} trong khoảng [-1, +1].</li>
 *   <li>Mua 1 món: demand +{@code unitImpact} (đắt dần). Bán 1 món: -unitImpact (rẻ dần).</li>
 *   <li>Hệ số giá = 1 + 0.5 × demand → giá dao động trong [x0.5, x1.5] giá gốc.</li>
 *   <li>Hồi về gốc: demand tiến về 0 với tốc độ {@code recoveryPerHour} mỗi giờ
 *       (tính lười theo thời gian thực, không cần tick loop).</li>
 *   <li>Lưu JSON {@code config/rankquest/economyshop/dynamic.json} - restart không mất.</li>
 * </ul>
 */
public final class ShopPricing {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Biên độ giá tối đa so với giá gốc (0.5 = ±50%). */
    public static final double MAX_SHIFT = 0.5;
    /** Thay đổi cung cầu mỗi MÓN đồ giao dịch (1 stack 64 = ±0.32). */
    public static final double UNIT_IMPACT = 1.0 / 200.0;
    /** Tốc độ hồi về giá gốc mỗi giờ (1.0 toàn bộ khoảng; 0.1 = hồi hết trong 10 giờ). */
    public static final double RECOVERY_PER_HOUR = 0.1;

    private static final Map<String, double[]> DEMAND = new ConcurrentHashMap<>();
    private static final AtomicInteger UNSAVED_CHANGES = new AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicLong LAST_RECOVERY =
            new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());

    private ShopPricing() {
    }

    /** Gọi 1 lần lúc SERVER_STARTED: nạp file + đăng ký sự kiện mua hàng + lưu lúc tắt. */
    public static void init() {
        load();
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> save());
        LOGGER.info("[ShopGiaDong] sẵn sàng (biên độ ±{}%, hồi {}/giờ)",
                Math.round(MAX_SHIFT * 100), RECOVERY_PER_HOUR);
    }

    // ================= giá =================

    /** Giá mua hiện tại của 1 item (giá gốc × hệ số cung cầu). */
    public static java.math.BigDecimal buyPrice(String itemId, java.math.BigDecimal base) {
        return base.multiply(java.math.BigDecimal.valueOf(factor(itemId)))
                .setScale(0, java.math.RoundingMode.HALF_UP).max(java.math.BigDecimal.ONE);
    }

    /** Giá bán hiện tại của 1 item. */
    public static java.math.BigDecimal sellPrice(String itemId, java.math.BigDecimal base) {
        return buyPrice(itemId, base);
    }

    /** Hệ số giá của item (1.0 = giá gốc). */
    public static double factor(String itemId) {
        return 1.0 + MAX_SHIFT * demandOf(itemId);
    }

    public static double demandOf(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return 0;
        }
        applyRecovery();
        double[] d = DEMAND.get(key(itemId));
        return d == null ? 0 : clamp(d[0]);
    }

    // ================= thay đổi cung cầu =================

    /** Sau khi MUA thành công {@code count} món (giá tăng dần). */
    public static void onBuy(String itemId, int count) {
        change(itemId, Math.abs(count) * UNIT_IMPACT);
    }

    /** Sau khi BÁN thành công {@code count} món (giá giảm dần). */
    public static void onSell(String itemId, int count) {
        change(itemId, -Math.abs(count) * UNIT_IMPACT);
    }

    /** Sau khi bán nguyên shulker: từng loại item bên trong. */
    public static void onSell(Map<String, Integer> soldByItem) {
        if (soldByItem == null) {
            return;
        }
        for (var e : soldByItem.entrySet()) {
            onSell(e.getKey(), e.getValue());
        }
    }

    private static void change(String itemId, double delta) {
        if (itemId == null || itemId.isBlank() || delta == 0) {
            return;
        }
        String k = key(itemId);
        double[] d = DEMAND.computeIfAbsent(k, x -> new double[]{0});
        d[0] = clamp(d[0] + delta);
        if (UNSAVED_CHANGES.incrementAndGet() >= 128) {
            save();
        }
    }

    /** Hồi demand về 0 theo thời gian thực (lười - tính khi đọc). */
    private static void applyRecovery() {
        long now = System.currentTimeMillis();
        long last = LAST_RECOVERY.get();
        long elapsed = now - last;
        if (elapsed < 60_000L) { // chỉ quét mỗi phút
            return;
        }
        if (!LAST_RECOVERY.compareAndSet(last, now)) {
            return; // thread khác đã quét
        }
        double decay = RECOVERY_PER_HOUR * (elapsed / 3_600_000.0);
        if (decay <= 0) {
            return;
        }
        for (var e : DEMAND.entrySet()) {
            double v = e.getValue()[0];
            if (v > 0) {
                e.getValue()[0] = Math.max(0, v - decay);
            } else if (v < 0) {
                e.getValue()[0] = Math.min(0, v + decay);
            }
        }
    }

    private static double clamp(double v) {
        return Math.max(-1.0, Math.min(1.0, v));
    }

    private static String key(String itemId) {
        return itemId.trim().toLowerCase(java.util.Locale.ROOT);
    }

    // ================= lưu / nạp =================

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir()
                .resolve("rankquest").resolve("economyshop").resolve("dynamic.json");
    }

    private static void load() {
        Path f = file();
        try {
            Files.createDirectories(f.getParent());
            if (Files.exists(f)) {
                var parsed = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), Saved.class);
                if (parsed != null && parsed.demand != null) {
                    for (var e : parsed.demand.entrySet()) {
                        DEMAND.put(e.getKey(), new double[]{clamp(e.getValue())});
                    }
                    LAST_RECOVERY.set(parsed.savedAt);
                }
                LOGGER.info("[ShopGiaDong] nạp {} mức giá động từ file", DEMAND.size());
            }
        } catch (Exception e) {
            LOGGER.warn("[ShopGiaDong] không nạp được dynamic.json - bắt đầu mới: {}", e.toString());
        }
    }

    private static void save() {
        try {
            Saved s = new Saved();
            s.savedAt = LAST_RECOVERY.get();
            s.demand = new HashMap<>();
            for (var e : DEMAND.entrySet()) {
                s.demand.put(e.getKey(), e.getValue()[0]);
            }
            Files.writeString(file(), GSON.toJson(s), StandardCharsets.UTF_8);
            UNSAVED_CHANGES.set(0);
        } catch (Exception e) {
            LOGGER.warn("[ShopGiaDong] lưu dynamic.json lỗi: {}", e.toString());
        }
    }

    private static final class Saved {
        public long savedAt;
        public Map<String, Double> demand = new HashMap<>();
    }
}
