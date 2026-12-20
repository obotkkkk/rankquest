package com.rankquest.config;

import com.rankquest.api.RankQuestAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Registry reset config từng module - dùng cho {@code /rq reset <module>}.
 *
 * <p>Quy tắc (SPEC Reset Config):</p>
 * <ol>
 *   <li>Chỉ reset CONFIG - tuyệt đối KHÔNG đụng database/Point/Pet/quest/vé số/đấu giá.</li>
 *   <li>Config gốc lấy từ RESOURCE đóng gói trong JAR (không lấy file đã bị sửa làm gốc).</li>
 *   <li>Backup file hiện tại trước khi ghi; backup giữ lại để rollback.</li>
 *   <li>Reload thất bại -> khôi phục file backup (module không đứng nửa cũ nửa mới).</li>
 *   <li>Resource lỗi/không tồn tại -> KHÔNG xoá config hiện tại, báo lỗi.</li>
 * </ol>
 *
 * <p>Mỗi module tự đăng ký 1 entry trong onInitialize/SERVER_STARTED:
 * {@code ConfigResetRegistry.register("gachapet", "/rankquest/gachapet.json",
 * () -> Paths.get(".../gachapet.json"), () -> GpState.set(GpConfig.reload()))}.</p>
 */
public final class ConfigResetRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** 1 module có thể reset config. */
    public record Entry(String moduleId, String description, String resourcePath,
                        PathSupplier configPath, Runnable reload) {
        public interface PathSupplier {
            Path get();
        }
    }

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    private ConfigResetRegistry() {
    }

    /** Đăng ký (idempotent - đăng ký lại ghi đè description/resource). */
    public static synchronized void register(String moduleId, String description,
                                             String resourcePath,
                                             Entry.PathSupplier configPath, Runnable reload) {
        if (moduleId == null || moduleId.isBlank() || resourcePath == null || configPath == null) {
            return;
        }
        ENTRIES.put(moduleId.toLowerCase(java.util.Locale.ROOT),
                new Entry(moduleId, description == null ? "" : description,
                        resourcePath, configPath, reload == null ? () -> { } : reload));
    }

    public static synchronized List<Entry> all() {
        return List.copyOf(ENTRIES.values());
    }

    public static synchronized Entry get(String moduleId) {
        return moduleId == null ? null
                : ENTRIES.get(moduleId.toLowerCase(java.util.Locale.ROOT));
    }

    /** Kết quả 1 lần reset. */
    public record ResetResult(boolean ok, String message, Path backupPath) {
    }

    /**
     * Reset config của 1 module về mặc định trong JAR (có backup + rollback khi reload lỗi).
     *
     * @param moduleId id module
     * @param actor    tên admin (ghi log)
     */
    public static ResetResult reset(String moduleId, String actor) {
        Entry entry = get(moduleId);
        if (entry == null) {
            return new ResetResult(false, "Không có module nào tên '" + moduleId
                    + "' đăng ký reset. Dùng /rq reset list.", null);
        }
        Path configPath = entry.configPath().get();
        if (configPath == null) {
            return new ResetResult(false, "Module " + moduleId + " không khai báo đường dẫn config.", null);
        }
        // 1. Đọc resource gốc từ JAR - KHÔNG có thì dừng, không đụng file hiện tại
        String defaultContent;
        try (InputStream in = ConfigResetRegistry.class.getResourceAsStream(entry.resourcePath())) {
            if (in == null) {
                // thử qua context classloader (resource nằm trong jar module khác)
                var cl = Thread.currentThread().getContextClassLoader();
                try (InputStream in2 = cl == null ? null : cl.getResourceAsStream(
                        entry.resourcePath().substring(1))) {
                    if (in2 == null) {
                        return new ResetResult(false, "Không tìm thấy config mặc định "
                                + entry.resourcePath() + " trong JAR - giữ nguyên config hiện tại.", null);
                    }
                    defaultContent = new String(in2.readAllBytes(), StandardCharsets.UTF_8);
                }
            } else {
                defaultContent = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return new ResetResult(false, "Không đọc được config mặc định: " + e, null);
        }
        // 2. Backup file hiện tại (nếu có)
        Path backup = null;
        try {
            Files.createDirectories(configPath.getParent());
            if (Files.exists(configPath)) {
                Path backupDir = configPath.getParent().resolve("backup");
                Files.createDirectories(backupDir);
                backup = backupDir.resolve(configPath.getFileName() + "-"
                        + moduleId + "-" + System.currentTimeMillis() + ".bak");
                Files.copy(configPath, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            // 3. Ghi config mặc định
            Files.writeString(configPath, defaultContent, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return new ResetResult(false, "Không ghi được config/backup: " + e, backup);
        }
        // 4. Reload module; thất bại -> rollback về backup
        try {
            entry.reload().run();
        } catch (Exception e) {
            LOGGER.error("[RankQuest] reload '{}' lỗi sau reset (actor {}): {} - ROLLBACK",
                    moduleId, actor, e.toString());
            if (backup != null && Files.exists(backup)) {
                try {
                    Files.copy(backup, configPath, StandardCopyOption.REPLACE_EXISTING);
                    entry.reload().run();
                    return new ResetResult(false, "Reload thất bại - ĐÃ ROLLBACK về config cũ. Lỗi: "
                            + e, backup);
                } catch (Exception e2) {
                    return new ResetResult(false, "Reload thất bại và rollback cũng lỗi: " + e2, backup);
                }
            }
            return new ResetResult(false, "Reload thất bại (không có backup để rollback): " + e, null);
        }
        LOGGER.info("[RankQuest] reset config '{}' về mặc định (actor {}, backup {})",
                moduleId, actor, backup);
        return new ResetResult(true, "Đã reset config '" + moduleId
                + "' về mặc định" + (backup != null
                ? " (backup: " + backup.getFileName() + ")" : " (file mới tạo)") + ".", backup);
    }

    /** Reset nhiều module (resetall) - chỉ config, không đụng database. */
    public static List<ResetResult> resetAll(String actor) {
        List<ResetResult> results = new ArrayList<>();
        for (Entry entry : all()) {
            results.add(reset(entry.moduleId(), actor));
        }
        return results;
    }
}
