package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cài đặt hiển thị Pet theo từng người chơi (SPEC: Ẩn/Hiện Pet trong GUI /pet).
 *
 * <p><b>Luật dữ liệu:</b></p>
 * <ul>
 *   <li>Lưu theo <b>UUID</b> (không theo tên - tên có thể đổi), bảng
 *       {@code gachapet_settings} - migration module, append-only, không đụng dữ liệu cũ.</li>
 *   <li>Mặc định khi chưa có dữ liệu: Pet ĐƯỢC hiển thị.</li>
 *   <li>Cache trong RAM: đọc tức thì mỗi tick (mixin tracking hỏi); ghi DB CHỈ khi đổi
 *       trạng thái, qua DatabaseManager async (không ghi mỗi tick, không block server).</li>
 *   <li>Trạng thái giữ nguyên qua: đổi pet, unequip/equip lại, chết/hồi sinh, relog,
 *       restart server, đổi dimension.</li>
 * </ul>
 *
 * <p><b>Ý nghĩa:</b> {@code petVisible = false} chỉ ảnh hưởng HIỂN THỊ với chính chủ
 * (per-viewer, dùng packet tracking filter). Không unequip, không tắt buff, không đổi
 * dữ liệu/entity Pet.</p>
 */
public final class GpVisibilitySettings {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    /** owner UUID -> petVisible (thiếu = true / hiển thị). */
    private static final Map<UUID, Boolean> CACHE = new ConcurrentHashMap<>();
    /** Id migration module - bảng cài đặt gachapet. */
    public static final String MODULE_ID = "rankquest-gachapet";

    private GpVisibilitySettings() {
    }

    /** Migration v1: bảng cài đặt theo UUID. Gọi 1 lần khi bootstrap (idempotent). */
    public static void registerMigrations() {
        var db = RankQuestAPI.database();
        if (db == null) {
            return;
        }
        db.registerModuleMigrations(MODULE_ID, java.util.List.<String[]>of(new String[]{
                """
                CREATE TABLE IF NOT EXISTS gachapet_settings (
                    player_uuid TEXT PRIMARY KEY,
                    pet_visible INTEGER NOT NULL DEFAULT 1,
                    updated_at  INTEGER NOT NULL
                )
                """
        }));
    }

    /** Pet đang hiển thị với chính chủ? (cache - gọi được mỗi tick/mixin, không DB). */
    public static boolean isVisible(UUID owner) {
        return owner == null || CACHE.getOrDefault(owner, Boolean.TRUE);
    }

    /** Đổi trạng thái hiển thị: cập nhật cache NGAY + ghi DB bất đồng bộ. */
    public static void setVisible(UUID owner, boolean visible) {
        if (owner == null) {
            return;
        }
        CACHE.put(owner, visible);
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            return; // cache vẫn đúng phiên này; DB sẽ ghi khi lần set sau hoặc bỏ qua an toàn
        }
        db.async("gachapet.visibility." + owner, () -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT INTO gachapet_settings(player_uuid, pet_visible, updated_at) VALUES (?, ?, ?) "
                            + "ON CONFLICT(player_uuid) DO UPDATE SET pet_visible = excluded.pet_visible, "
                            + "updated_at = excluded.updated_at")) {
                ps.setString(1, owner.toString());
                ps.setInt(2, visible ? 1 : 0);
                ps.setLong(3, System.currentTimeMillis() / 1000L);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.warn("[GachaPet] khong luu trang thai hien thi pet cho {}: {}",
                        owner, e.toString());
            }
        });
    }

    /**
     * Nạp trạng thái từ DB lên cache (bất đồng bộ) rồi callback trên server thread.
     * Dùng khi join để trạng thái lưu trước đó áp dụng NGAY trước khi pet được sinh lại
     * (tránh chớp mắt hiện rồi ẩn).
     */
    public static void loadAsync(UUID owner, Runnable after) {
        if (owner == null) {
            if (after != null) {
                after.run();
            }
            return;
        }
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            if (after != null) {
                after.run();
            }
            return;
        }
        db.async("gachapet.visibility.load." + owner, () -> {
            Boolean visible = null;
            try {
                // Tự chữa lành race khởi động: bot/fake-player có thể join TRƯỚC khi
                // migration module chạy xong -> tạo bảng ngay tại đây (idempotent).
                try (Statement st = db.connection().createStatement()) {
                    st.execute("CREATE TABLE IF NOT EXISTS gachapet_settings ("
                            + "player_uuid TEXT PRIMARY KEY, "
                            + "pet_visible INTEGER NOT NULL DEFAULT 1, "
                            + "updated_at  INTEGER NOT NULL)");
                }
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT pet_visible FROM gachapet_settings WHERE player_uuid = ?")) {
                    ps.setString(1, owner.toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            visible = rs.getInt(1) != 0;
                        }
                    }
                }
            } catch (SQLException e) {
                LOGGER.warn("[GachaPet] khong doc trang thai hien thi pet cho {}: {}",
                        owner, e.toString());
            }
            if (visible != null) {
                CACHE.put(owner, visible);
            }
            Runnable finish = after;
            var server = RankQuestAPI.server();
            if (finish != null) {
                if (server != null) {
                    server.execute(finish);
                } else {
                    finish.run();
                }
            }
        });
    }

    /** Dọn cache khi viewer disconnect (DB vẫn giữ trạng thái - tránh memory leak). */
    public static void forget(UUID owner) {
        if (owner != null) {
            CACHE.remove(owner);
        }
    }
}
