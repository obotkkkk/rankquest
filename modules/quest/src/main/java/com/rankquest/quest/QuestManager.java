package com.rankquest.quest;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.NameKey;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Nhiem vu ngay: so luong theo quests.json (mac dinh 5 loai x 3 do kho x 4 mau = 60/luot),
 * chong trung, gioi han 3 quest active,
 * deadline, thuong va phat.
 *
 * Moi thao tac DB chay tren thread DB (db.async). Lenh/goi GUI nhan ket qua qua callback
 * duoc day ve server thread.
 */
public final class QuestManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    /** Mui gio + gio reset hang ngay (doc tu quests.json: settings.zone / resetHour / resetMinute). */
    public static volatile ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    public static volatile int RESET_HOUR = 0;
    public static volatile int RESET_MINUTE = 0;
    /** So gio moi lan lam moi danh sach nhiem vu (12 = 2 lan/ngay). */
    public static volatile int ROTATION_HOURS = 12;
    private static int questsPerDay(QuestTemplates templates) {
        return templates.settings().totalPerDifficulty() * Difficulty.values().length;
    }

    public record DailyEntry(String questId, QuestTemplate template, int slot, int taken, int slotsTotal) {
    }

    public record PlayerQuest(long id, String questId, QuestTemplate template, int progress, int required,
                              String status, long deadlineAt) {

        public boolean done() {
            return "DONE".equals(status);
        }
    }

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final QuestTemplates templates;
    private final Random random = new Random();
    private final java.nio.file.Path exportDir;
    private final ConcurrentHashMap<ProgressKey, Integer> progressBuffer = new ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean progressFlushScheduled =
            new java.util.concurrent.atomic.AtomicBoolean();
    private record ProgressKey(String name, QuestType type, String target) {}

    public QuestManager(DatabaseManager db, EconomyManager economy, QuestTemplates templates) {
        this.db = db;
        this.economy = economy;
        this.templates = templates;
        var st = templates.settings();
        try {
            ZONE = ZoneId.of(st.zone());
        } catch (RuntimeException e) {
            LOGGER.warn("[RankQuest] mui gio '{}' khong hop le, dung Asia/Ho_Chi_Minh", st.zone());
            ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
        }
        RESET_HOUR = Math.max(0, Math.min(23, st.resetHour()));
        RESET_MINUTE = Math.max(0, Math.min(59, st.resetMinute()));
        ROTATION_HOURS = Math.max(1, Math.min(24, st.rotationHours()));
        invalidateToday();
        this.exportDir = templates.file().getParent().resolve("daily");
    }

    /** Ghi danh sach nhiem vu cua ngay ra JSON (de xem lai / doi chieu). */
    private void exportDaily(String day, List<String> templateIds) {
        try {
            java.nio.file.Files.createDirectories(exportDir);
            StringBuilder sb = new StringBuilder();
            sb.append("{\n  \"day\": \"").append(day).append("\",\n  \"quests\": [\n");
            for (int i = 0; i < templateIds.size(); i++) {
                QuestTemplate t = templates.get(templateIds.get(i));
                if (t == null) {
                    continue;
                }
                sb.append("    {\"template\": \"").append(t.id())
                        .append("\", \"type\": \"").append(t.type().name())
                        .append("\", \"difficulty\": \"").append(t.difficulty().name())
                        .append("\", \"target\": \"").append(t.target())
                        .append("\", \"amount\": ").append(t.amount())
                        .append(", \"reward\": ").append(t.reward()).append("}");
                if (i < templateIds.size() - 1) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ]\n}\n");
            java.nio.file.Files.writeString(exportDir.resolve(day + ".json"), sb.toString(),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LOGGER.warn("[RankQuest] khong ghi duoc file nhiem vu ngay: {}", e.toString());
        }
    }

    /** Doc lai quests.json (settings + mau) va ap lai gio reset / khung lam moi. */
    public void reloadTemplates() {
        templates.reload();
        var st = templates.settings();
        try {
            ZONE = ZoneId.of(st.zone());
        } catch (RuntimeException e) {
            ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
        }
        RESET_HOUR = Math.max(0, Math.min(23, st.resetHour()));
        RESET_MINUTE = Math.max(0, Math.min(59, st.resetMinute()));
        ROTATION_HOURS = Math.max(1, Math.min(24, st.rotationHours()));
        invalidateToday();
    }

    /** Xoa cache khoa ky (sau reload cau hinh / doi mui gio / sang ngay moi). */
    public static void invalidateToday() {
        todayCache = "";
        todayCacheAt = 0L;
    }

    public QuestTemplates templates() {
        return templates;
    }

    /**
     * Khoa ky nhiem vu: chia ngay thanh cac khung ROTATION_HOURS gio, tinh tu gio reset.
     * vd rotationHours=12, resetHour=0 => "2026-12-09#0" va "2026-12-09#1".
     * rotationHours=24 => chi con "2026-12-09".
     */
    private static volatile String todayCache = "";
    private static volatile long todayCacheAt;

    public static String today() {
        // goi rat nhieu (moi tick + moi lan mo GUI) -> cache 1 giay, tranh tao object lien tuc
        long nowMs = System.currentTimeMillis();
        String cached = todayCache;
        if (!cached.isEmpty() && nowMs - todayCacheAt < 1000L) {
            return cached;
        }
        String value = computeToday();
        todayCache = value;
        todayCacheAt = nowMs;
        return value;
    }

    private static String computeToday() {
        java.time.ZonedDateTime now = java.time.ZonedDateTime.now(ZONE);
        java.time.ZonedDateTime start = now.toLocalDate().atTime(RESET_HOUR, RESET_MINUTE).atZone(ZONE);
        if (now.isBefore(start)) {
            start = start.minusDays(1);
        }
        long hours = java.time.Duration.between(start, now).toHours();
        String date = start.toLocalDate().toString();
        if (ROTATION_HOURS >= 24) {
            return date;
        }
        return date + "#" + (hours / ROTATION_HOURS);
    }

    /** Phan ngay (bo hau to "#n") de dung cho lich su chong trung. */
    private static String datePart(String dayKey) {
        int i = dayKey.indexOf('#');
        return i < 0 ? dayKey : dayKey.substring(0, i);
    }

    // ---------------- rotation ----------------

    /** Dam bao hom nay co du so nhiem vu theo cau hinh. Goi luc start + moi lan mo GUI. */
    public void ensureRotation() {
        try {
            db.sync(this::ensureRotationLocked);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong tao duoc nhiem vu ngay: {}", e.toString());
        }
    }

    /** Đổi vòng theo task DB, không block server thread. */
    public void ensureRotationAsync() {
        db.async("quest.ensureRotation", () -> {
            try {
                ensureRotationLocked();
            } catch (Exception e) {
                LOGGER.error("[RankQuest] khong tao duoc nhiem vu ngay: {}", e.toString());
            }
        });
    }

    private Void ensureRotationLocked() throws SQLException {
        String day = today();
        int expected = questsPerDay(templates);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM daily_quests WHERE day = ?")) {
            ps.setString(1, day);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) >= expected) {
                    return null;
                }
            }
        }
        generateLocked(day);
        return null;
    }

    /** Khoa chong trung trong ngay: MOVE/JUMP duoc phep lap target (khac so luong). */
    private static String dailyKey(QuestType type, QuestTemplate t) {
        if (type == QuestType.MOVE || type == QuestType.JUMP) {
            return type + "|" + t.id();
        }
        return type + "|" + t.target();
    }

    private void generateLocked(String day) throws SQLException {
        Connection conn = db.connection();
        Set<String> recent = new HashSet<>();
        int rotationDays = templates.settings().rotationDays();
        if (rotationDays > 0) {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT template_id FROM quest_rotation_history WHERE day >= ?")) {
            ps.setString(1, LocalDate.parse(datePart(day)).minusDays(rotationDays).toString());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    recent.add(rs.getString(1));
                }
            }
        }
        }

        List<String> picked = new ArrayList<>();
        Set<String> pickedIds = new LinkedHashSet<>();
        Set<String> dailyKeys = new HashSet<>();
        int slot = 0;

        for (Difficulty diff : Difficulty.values()) {
            for (QuestType type : QuestType.values()) {
                int count = templates.settings().countFor(diff, type);
                if (count <= 0) {
                    continue;
                }
                List<QuestTemplate> pool = new ArrayList<>(templates.byCombo(type, diff));
                Collections.shuffle(pool, random);
                int need = count;
                for (QuestTemplate t : pool) {
                    if (need == 0) {
                        break;
                    }
                    if (recent.contains(t.id()) || pickedIds.contains(t.id())) {
                        continue;
                    }
                    String key = dailyKey(type, t);
                    if (dailyKeys.contains(key)) {
                        continue;
                    }
                    picked.add(t.id());
                    pickedIds.add(t.id());
                    dailyKeys.add(key);
                    need--;
                }
                // Khong du mau "chua dung gan day" -> lay mau cu nhat trong nhom
                if (need > 0) {
                    for (QuestTemplate t : pool) {
                        if (need == 0) {
                            break;
                        }
                        if (pickedIds.contains(t.id())) {
                            continue;
                        }
                        String key = dailyKey(type, t);
                        if (dailyKeys.contains(key)) {
                            continue;
                        }
                        picked.add(t.id());
                        pickedIds.add(t.id());
                        dailyKeys.add(key);
                        need--;
                    }
                }
                if (need > 0) {
                    LOGGER.warn("[RankQuest] thieu mau nhiem vu cho {} {}: thieu {}", type, diff, need);
                }
            }
        }

        int expected = questsPerDay(templates);
        if (picked.size() < expected) {
            LOGGER.warn("[RankQuest] chi tao duoc {}/{} nhiem vu ngay {}", picked.size(), expected, day);
        }

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try (PreparedStatement del = conn.prepareStatement("DELETE FROM daily_quests WHERE day = ?");
             PreparedStatement ins = conn.prepareStatement(
                     "INSERT INTO daily_quests(day, quest_id, template_id, slot) VALUES (?, ?, ?, ?)");
             PreparedStatement hist = conn.prepareStatement(
                     "INSERT OR IGNORE INTO quest_rotation_history(template_id, day) VALUES (?, ?)")) {
            del.setString(1, day);
            del.executeUpdate();

            for (int i = 0; i < picked.size(); i++) {
                String templateId = picked.get(i);
                String questId = day + "#" + (i + 1);
                ins.setString(1, day);
                ins.setString(2, questId);
                ins.setString(3, templateId);
                ins.setInt(4, slot++);
                ins.addBatch();

                hist.setString(1, templateId);
                hist.setString(2, day);
                hist.addBatch();
            }
            ins.executeBatch();
            hist.executeBatch();
            conn.commit();
            exportDaily(day, picked);
            LOGGER.info("[RankQuest] tao {} nhiem vu cho ngay {}", picked.size(), day);
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    /** Admin: tao lai danh sach nhiem vu cua hom nay. */
    public void regenerateToday() {
        db.async("quest.regenerate", () -> {
            try {
                String day = today();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "DELETE FROM daily_quests WHERE day = ?")) {
                    ps.setString(1, day);
                    ps.executeUpdate();
                }
                generateLocked(day);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] khong tao lai duoc nhiem vu: {}", e.toString());
            }
        });
    }

    /** Danh sach nhiem vu hom nay (co so slot da nhan). */
    public List<DailyEntry> daily() {
        String day = today();
        try {
            return db.sync(() -> dailyLocked(day));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong doc duoc nhiem vu ngay: {}", e.toString());
            return List.of();
        }
    }

    private List<DailyEntry> dailyLocked(String day) throws SQLException {
        List<DailyEntry> out = new ArrayList<>();
        int slotsTotal = templates.settings().slotsPerQuest();
        String sql = "SELECT d.quest_id, d.template_id, d.slot, "
                + "(SELECT COUNT(*) FROM daily_quest_takes t WHERE t.day = d.day AND t.quest_id = d.quest_id) "
                + "FROM daily_quests d WHERE d.day = ? ORDER BY d.slot";
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            ps.setString(1, day);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    QuestTemplate t = templates.get(rs.getString(2));
                    if (t == null) {
                        continue;
                    }
                    out.add(new DailyEntry(rs.getString(1), t, rs.getInt(3), rs.getInt(4), slotsTotal));
                }
            }
        }
        return out;
    }

    /** An nhiem vu khoi danh sach khi da co bao nhieu nguoi nhan (mac dinh 1). */
    public int hideWhenTakenBy() {
        return Math.max(1, templates.settings().hideWhenTakenBy());
    }

    /** So slot hien thi (khong vuot qua so nguoi can de an). */
    public int shownSlots(QuestManager.DailyEntry entry) {
        return Math.min(entry.slotsTotal(), hideWhenTakenBy());
    }

    // ---------------- nhan nhiem vu ----------------

    public void accept(String playerName, String questId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        String day = today();
        db.async("quest.accept", () -> {
            String result;
            try {
                result = acceptLocked(name, day, questId);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi nhan nhiem vu: {}", e.toString());
                result = "§cLỗi cơ sở dữ liệu, thử lại sau.";
            }
            String message = result;
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> reply.accept(message));
            } else {
                reply.accept(message);
            }
        });
    }

    /** Ban dong bo (test/admin): tra ve thong bao. */
    public String acceptSync(String playerName, String questId) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> acceptLocked(name, today(), questId));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi nhan nhiem vu (sync): {}", e.toString());
            return "§cLỗi cơ sở dữ liệu";
        }
    }

    /** Template id cua 1 quest trong ngay (dung cho HUD). */
    private String templateIdOf(String day, String questId) {
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT template_id FROM daily_quests WHERE day = ? AND quest_id = ?")) {
                    ps.setString(1, day);
                    ps.setString(2, questId);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getString(1) : null;
                    }
                }
            });
        } catch (Exception e) {
            return null;
        }
    }

    private String acceptLocked(String name, String day, String questId) throws SQLException {
        Connection conn = db.connection();

        String templateId = null;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT template_id FROM daily_quests WHERE day = ? AND quest_id = ?")) {
            ps.setString(1, day);
            ps.setString(2, questId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    templateId = rs.getString(1);
                }
            }
        }
        if (templateId == null) {
            return "§cNhiệm vụ không tồn tại hoặc đã hết hạn.";
        }
        QuestTemplate template = templates.get(templateId);
        if (template == null) {
            return "§cMẫu nhiệm vụ đã bị tắt.";
        }

        int maxActive = templates.settings().maxActive() + RankQuestAPI.perks(name).questSlots();
        if (countInt(conn, "SELECT COUNT(*) FROM player_quests WHERE player_name = ? AND status = 'ACTIVE'", name)
                >= maxActive) {
            return "§cBạn đã có " + maxActive + " nhiệm vụ đang làm (rank của bạn cho tối đa "
                    + maxActive + ").";
        }
        if (countInt(conn, "SELECT COUNT(*) FROM daily_quest_takes WHERE day = ? AND quest_id = ?",
                day, questId) >= templates.settings().slotsPerQuest()) {
            return "§cNhiệm vụ này đã hết slot.";
        }
        // Da nhan roi chi tinh nhiem vu con hieu luc (huy/het han thi duoc nhan lai)
        long existingId = -1;
        String existingStatus = null;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, status FROM player_quests WHERE player_name = ? AND day = ? AND quest_id = ?")) {
            ps.setString(1, name);
            ps.setString(2, day);
            ps.setString(3, questId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    existingId = rs.getLong(1);
                    existingStatus = rs.getString(2);
                }
            }
        }
        // ACTIVE/DONE/CLEARED = da nhan va chua bo -> khong nhan lai (chong farm thuong)
        if ("ACTIVE".equals(existingStatus) || "DONE".equals(existingStatus)
                || "CLEARED".equals(existingStatus)) {
            return "§cBạn đã nhận nhiệm vụ này rồi.";
        }
        // MOVE/JUMP: khong cho giu 2 nhiem vu cung loai, vi 1 lan nhay/di se tinh cho ca 2.
        QuestType type = template.type();
        if (type == QuestType.JUMP || type == QuestType.MOVE) {
            int limit = Math.max(1, templates.settings().maxActiveMoveJump());
            int sameType = countInt(conn,
                    "SELECT COUNT(*) FROM player_quests WHERE player_name = ? AND status = 'ACTIVE' AND type = ?",
                    name, type.name());
            if (sameType >= limit) {
                return "§cBạn đang có nhiệm vụ " + (type == QuestType.JUMP ? "nhảy" : "di chuyển")
                        + " rồi. Hoàn thành nhiệm vụ đó trước rồi mới nhận tiếp"
                        + " (tránh 1 lần làm được 2 nhiệm vụ).";
            }
        }

        long now = System.currentTimeMillis() / 1000L;
        long deadline = now + templates.settings().deadlineHours() * 3600L;

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        // dong cu da huy/het han -> dung lai (tranh vi pham UNIQUE va loi "da nhan roi")
        String upsertSql = existingId > 0
                ? "UPDATE player_quests SET template_id = ?, type = ?, difficulty = ?, target = ?, required = ?, "
                        + "progress = 0, reward = ?, status = 'ACTIVE', accepted_at = ?, deadline_at = ? WHERE id = ?"
                : "INSERT INTO player_quests(player_name, day, quest_id, template_id, type, difficulty, target, "
                        + "required, progress, reward, status, accepted_at, deadline_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, 'ACTIVE', ?, ?)";
        try (PreparedStatement ins = conn.prepareStatement(upsertSql);
             PreparedStatement take = conn.prepareStatement(
                     "INSERT OR IGNORE INTO daily_quest_takes(day, quest_id, player_name, taken_at) "
                             + "VALUES (?, ?, ?, ?)")) {
            if (existingId > 0) {
                ins.setString(1, template.id());
                ins.setString(2, template.type().name());
                ins.setString(3, template.difficulty().name());
                ins.setString(4, template.target());
                ins.setInt(5, template.amount());
                ins.setInt(6, template.reward());
                ins.setLong(7, now);
                ins.setLong(8, deadline);
                ins.setLong(9, existingId);
            } else {
                ins.setString(1, name);
                ins.setString(2, day);
                ins.setString(3, questId);
                ins.setString(4, template.id());
                ins.setString(5, template.type().name());
                ins.setString(6, template.difficulty().name());
                ins.setString(7, template.target());
                ins.setInt(8, template.amount());
                ins.setInt(9, template.reward());
                ins.setLong(10, now);
                ins.setLong(11, deadline);
            }
            ins.executeUpdate();

            take.setString(1, day);
            take.setString(2, questId);
            take.setString(3, name);
            take.setLong(4, now);
            take.executeUpdate();

            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }

        return "§aĐã nhận nhiệm vụ: §f" + template.describe()
                + " §7(thưởng §e" + template.reward() + " Point§7, hạn "
                + templates.settings().deadlineHours() + " giờ).";
    }

    private static int countInt(Connection conn, String sql, String... args) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                ps.setString(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // ---------------- tien do ----------------

    /** Cong tien do cho moi quest ACTIVE trung type + target. Chay async tren thread DB. */
    public void addProgress(String playerName, QuestType type, String target, int delta) {
        String name = NameKey.of(playerName);
        if (name.isEmpty() || delta <= 0) {
            return;
        }
        String normalizedTarget = target.contains(":") ? target : "minecraft:" + target;
        progressBuffer.merge(new ProgressKey(name, type, normalizedTarget), delta, Integer::sum);
        if (progressFlushScheduled.compareAndSet(false, true)) {
            db.async("quest.progress.flush.coalesced", () -> {
                progressFlushScheduled.set(false);
                flushProgress();
            });
        }
    }

    /** Gộp và flush tiến độ toàn server thành một task DB. */
    public void flushProgress() {
        if (progressBuffer.isEmpty()) {
            return;
        }
        java.util.Map<ProgressKey, Integer> batch = new java.util.LinkedHashMap<>();
        progressBuffer.entrySet().removeIf(entry -> {
            batch.put(entry.getKey(), entry.getValue());
            return true;
        });
        db.async("quest.progress.flush", () -> {
            try {
                for (var entry : batch.entrySet()) {
                    ProgressKey key = entry.getKey();
                    progressLocked(key.name(), key.type(), key.target(), entry.getValue());
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi flush tien do nhiem vu: {}", e.toString());
            }
        });
    }

    public void flushProgress(String playerName) {
        String name = NameKey.of(playerName);
        java.util.Map<ProgressKey, Integer> batch = new java.util.LinkedHashMap<>();
        progressBuffer.entrySet().removeIf(entry -> {
            if (entry.getKey().name().equals(name)) {
                batch.put(entry.getKey(), entry.getValue());
                return true;
            }
            return false;
        });
        if (batch.isEmpty()) {
            return;
        }
        db.async("quest.progress.flush." + name, () -> {
            try {
                for (var entry : batch.entrySet()) {
                    ProgressKey key = entry.getKey();
                    progressLocked(key.name(), key.type(), key.target(), entry.getValue());
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi flush tien do nhiem vu cho {}: {}", name, e.toString());
            }
        });
    }

    private void progressLocked(String name, QuestType type, String target, int delta) throws SQLException {
        Connection conn = db.connection();
        java.util.LinkedHashMap<Long, Integer> updates = new java.util.LinkedHashMap<>();
        java.util.List<Object[]> completed = new ArrayList<>();
        java.util.List<Object[]> uiUpdates = new ArrayList<>();

        String sql = "SELECT id, quest_id, template_id, required, progress, reward, difficulty FROM player_quests "
                + "WHERE player_name = ? AND status = 'ACTIVE' AND type = ? AND target = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, type.name());
            ps.setString(3, target);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong(1);
                    String questId = rs.getString(2);
                    QuestTemplate template = templates.get(rs.getString(3));
                    int required = rs.getInt(4);
                    int progress = rs.getInt(5);
                    int reward = rs.getInt(6);
                    String diffName = rs.getString(7);
                    int after = Math.min(required, progress + delta);
                    updates.put(id, after);
                    uiUpdates.add(new Object[]{questId, template, after, required});
                    if (after >= required) {
                        completed.add(new Object[]{questId, dayOf(conn, id), reward, template});
                    }
                }
            }
        }
        if (updates.isEmpty()) {
            return;
        }

        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try (PreparedStatement upd = conn.prepareStatement(
                "UPDATE player_quests SET progress = ? WHERE id = ?")) {
            for (var e : updates.entrySet()) {
                upd.setInt(1, e.getValue());
                upd.setLong(2, e.getKey());
                upd.addBatch();
            }
            upd.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(oldAutoCommit);
        }

        int bonusPct = RankQuestAPI.perks(name).rewardBonusPct();
        for (Object[] c : completed) {
            String questId = (String) c[0];
            String day = (String) c[1];
            int base = (Integer) c[2];
            int reward = bonusPct > 0 ? base + base * bonusPct / 100 : base;
            c[2] = reward; // de thong bao hien dung so Point
            markDoneAndReward(conn, name, questId, day, reward);
        }
        pushToHud(name, uiUpdates, completed);
    }

    private static String dayOf(Connection conn, long playerQuestId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT day FROM player_quests WHERE id = ?")) {
            ps.setLong(1, playerQuestId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : today();
            }
        }
    }

    /** Day tien do len thanh bossbar + thong bao hoan thanh cho ca server (chay tren server thread). */
    private void pushToHud(String name, java.util.List<Object[]> uiUpdates, java.util.List<Object[]> completed) {
        var server = RankQuestAPI.server();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayerByName(name);
            for (Object[] u : uiUpdates) {
                String questId = (String) u[0];
                QuestTemplate template = (QuestTemplate) u[1];
                int progress = (Integer) u[2];
                int required = (Integer) u[3];
                if (template == null) {
                    continue;
                }
                if (player != null) {
                    QuestHud.update(player, questId, template.type(), template.difficulty(),
                            template.describe(), progress, required);
                }
            }
            for (Object[] c : completed) {
                String questId = (String) c[0];
                int reward = (Integer) c[2];
                QuestTemplate template = (QuestTemplate) c[3];
                QuestHud.remove(name, questId);
                if (template == null) {
                    continue;
                }
                server.getPlayerList().broadcastSystemMessage(
                        net.minecraft.network.chat.Component.literal(
                                "§6[RankQuest] §e" + name + " §ađã hoàn thành nhiệm vụ §f"
                                        + template.describe() + " §avà nhận §e" + reward + " Point§a!"), false);
                if (player != null) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            "§a+§e" + reward + " Point §7(nhiệm vụ: §f" + template.describe() + "§7)"));
                }
            }
        });
    }

    private void markDoneAndReward(Connection conn, String name, String questId, String day, int reward)
            throws SQLException {
        int changed;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE player_quests SET status = 'DONE' "
                        + "WHERE player_name = ? AND day = ? AND quest_id = ? AND status = 'ACTIVE'")) {
            ps.setString(1, name);
            ps.setString(2, day);
            ps.setString(3, questId);
            changed = ps.executeUpdate();
        }
        if (changed == 0) {
            return;
        }
        // Thuong 1 lan (idempotency key theo quest + player)
        economy.addDirect(name, reward, "quest.reward",
                "quest:" + day + ":" + questId + ":" + name, "system");
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE player_quest_stats SET completed = completed + 1 WHERE player_name = ?")) {
            ps.setString(1, name);
            if (ps.executeUpdate() == 0) {
                try (PreparedStatement ins = conn.prepareStatement(
                        "INSERT INTO player_quest_stats(player_name, completed, failed) VALUES (?, 1, 0)")) {
                    ins.setString(1, name);
                    ins.executeUpdate();
                }
            }
        }
    }

    /** Cac quest hom nay nguoi choi da nhan va chua huy (AN khoi danh sach). */
    public java.util.Set<String> acceptedToday(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                java.util.Set<String> out = new java.util.HashSet<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT quest_id FROM player_quests WHERE player_name = ? AND day = ? "
                                + "AND status IN ('ACTIVE', 'DONE', 'CLEARED')")) {
                    ps.setString(1, name);
                    ps.setString(2, today());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(rs.getString(1));
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            return java.util.Set.of();
        }
    }

    /** Tat ca quest cua hom nay theo trang thai (de to mau trong GUI). */
    public List<PlayerQuest> todayQuests(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                List<PlayerQuest> out = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT id, quest_id, template_id, progress, required, status, deadline_at "
                                + "FROM player_quests WHERE player_name = ? AND day = ? "
                                + "AND status IN ('ACTIVE', 'DONE', 'EXPIRED') ORDER BY id DESC")) {
                    ps.setString(1, name);
                    ps.setString(2, today());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            QuestTemplate t = templates.get(rs.getString(3));
                            if (t == null) {
                                continue;
                            }
                            out.add(new PlayerQuest(rs.getLong(1), rs.getString(2), t,
                                    rs.getInt(4), rs.getInt(5), rs.getString(6), rs.getLong(7)));
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    /**
     * Reset luc 00:00 (gio Viet Nam): quest ACTIVE cua ngay cu chuyen EXPIRED (khong phat),
     * ngay moi tu sinh 36 nhiem vu moi.
     */
    public void rolloverNewDay() {
        db.async("quest.rollover", () -> {
            try {
                String day = today();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE player_quests SET status = 'EXPIRED' "
                                + "WHERE day < ? AND status = 'ACTIVE'")) {
                    ps.setString(1, day);
                    int n = ps.executeUpdate();
                    if (n > 0) {
                        LOGGER.info("[RankQuest] reset ngay moi: {} nhiem vu cu chuyen EXPIRED", n);
                    }
                }
                ensureRotationLocked();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi reset ngay moi: {}", e.toString());
            }
        });
    }

    // ---------------- huy nhiem vu ----------------

    /** So lan da huy hom nay. */
    public int cancelledToday(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> cancelCountLocked(db.connection(), name, today()));
        } catch (Exception e) {
            return 0;
        }
    }

    private static int cancelCountLocked(Connection conn, String name, String day) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT amount FROM quest_cancels WHERE player_name = ? AND day = ?")) {
            ps.setString(1, name);
            ps.setString(2, day);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static void bumpCancelLocked(Connection conn, String name, String day) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO quest_cancels(player_name, day, amount) VALUES (?, ?, 1) "
                        + "ON CONFLICT(player_name, day) DO UPDATE SET amount = amount + 1")) {
            ps.setString(1, name);
            ps.setString(2, day);
            ps.executeUpdate();
        }
    }

    /**
     * Don cac nhiem vu da xong / het han khoi GUI (chuyen sang CLEARED).
     * Khong xoa du lieu (van giu lich su + khong cho nhan lai de farm thuong).
     */
    public void clearDone(String playerName, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("quest.clearDone", () -> {
            String message;
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "UPDATE player_quests SET status = 'CLEARED' "
                            + "WHERE player_name = ? AND status IN ('DONE', 'EXPIRED')")) {
                ps.setString(1, name);
                int n = ps.executeUpdate();
                message = n == 0
                        ? "§7Không có nhiệm vụ nào để dọn."
                        : "§aĐã dọn §e" + n + "§a nhiệm vụ đã làm khỏi danh sách.";
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi don nhiem vu da lam: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            String out = message;
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> reply.accept(out));
            } else {
                reply.accept(out);
            }
        });
    }

    /** Huy nhiem vu dang lam: toi da cancelPerDay lan/ngay, tra lai slot. */
    public void cancel(String playerName, String questId, Consumer<String> reply) {
        String name = NameKey.of(playerName);
        db.async("quest.cancel", () -> {
            String message;
            try {
                message = cancelLocked(name, questId);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi huy nhiem vu: {}", e.toString());
                message = "§cLỗi cơ sở dữ liệu.";
            }
            String out = message;
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> reply.accept(out));
            } else {
                reply.accept(out);
            }
        });
    }

    private String cancelLocked(String name, String questId) throws SQLException {
        Connection conn = db.connection();
        int limit = templates.settings().cancelPerDay() + RankQuestAPI.perks(name).cancelPerDay();
        int used = cancelCountLocked(conn, name, today());
        if (used >= limit) {
            return "§cHôm nay bạn đã huỷ " + used + "/" + limit + " nhiệm vụ rồi.";
        }
        int changed;
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE player_quests SET status = 'CANCELLED' "
                        + "WHERE player_name = ? AND day = ? AND quest_id = ? AND status = 'ACTIVE'")) {
            ps.setString(1, name);
            ps.setString(2, today());
            ps.setString(3, questId);
            changed = ps.executeUpdate();
        }
        if (changed == 0) {
            return "§cKhông tìm thấy nhiệm vụ đang làm này.";
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM daily_quest_takes WHERE day = ? AND quest_id = ? AND player_name = ?")) {
            ps.setString(1, today());
            ps.setString(2, questId);
            ps.setString(3, name);
            ps.executeUpdate();
        }
        // dem lan huy vao bang rieng (dong quest co the bi dung lai khi nhan lai)
        bumpCancelLocked(conn, name, today());
        var mcServer = RankQuestAPI.server();
        if (mcServer != null) {
            mcServer.execute(() -> QuestHud.remove(name, questId));
        }
        return "§aĐã huỷ nhiệm vụ. Còn §e" + (limit - used - 1) + "§a lần huỷ hôm nay.";
    }

    // ---------------- het han ----------------

    public void expireFor(String playerName) {
        String name = NameKey.of(playerName);
        if (name.isEmpty()) {
            return;
        }
        db.async("quest.expire", () -> {
            try {
                expireLocked(name);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi xu ly het han nhiem vu: {}", e.toString());
            }
        });
    }

    private void expireLocked(String name) throws SQLException {
        Connection conn = db.connection();
        long now = System.currentTimeMillis() / 1000L;
        record Row(String questId, String day, Difficulty diff) {
        }
        List<Row> expired = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT quest_id, day, difficulty FROM player_quests "
                        + "WHERE player_name = ? AND status = 'ACTIVE' AND deadline_at < ?")) {
            ps.setString(1, name);
            ps.setLong(2, now);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    expired.add(new Row(rs.getString(1), rs.getString(2),
                            Difficulty.byName(rs.getString(3))));
                }
            }
        }
        for (Row row : expired) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE player_quests SET status = 'EXPIRED' "
                            + "WHERE player_name = ? AND day = ? AND quest_id = ? AND status = 'ACTIVE'")) {
                ps.setString(1, name);
                ps.setString(2, row.day());
                ps.setString(3, row.questId());
                if (ps.executeUpdate() == 0) {
                    continue;
                }
            }
            int penalty = row.diff() == null ? 10 : row.diff().penalty();
            economy.subtractUpToDirect(name, penalty, "quest.penalty",
                    "penalty:" + row.day() + ":" + row.questId() + ":" + name, "system");
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE player_quest_stats SET failed = failed + 1 WHERE player_name = ?")) {
                ps.setString(1, name);
                if (ps.executeUpdate() == 0) {
                    try (PreparedStatement ins = conn.prepareStatement(
                            "INSERT INTO player_quest_stats(player_name, completed, failed) VALUES (?, 0, 1)")) {
                        ins.setString(1, name);
                        ins.executeUpdate();
                    }
                }
            }
            var mcServer = RankQuestAPI.server();
            if (mcServer != null) {
                String questId = row.questId();
                mcServer.execute(() -> QuestHud.remove(name, questId));
            }
            LOGGER.info("[RankQuest] nhiem vu {} cua {} qua han (-{} Point)", row.questId(), name, penalty);
        }
    }

    // ---------------- truy van cho GUI ----------------

    public List<PlayerQuest> active(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> questsLocked(name, "ACTIVE", 10));
        } catch (Exception e) {
            return List.of();
        }
    }

    public List<PlayerQuest> recent(String playerName, int limit) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> questsLocked(name, null, limit));
        } catch (Exception e) {
            return List.of();
        }
    }

    public int completedCount(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> countInt(db.connection(),
                    "SELECT COALESCE(completed, 0) FROM player_quest_stats WHERE player_name = ?", name));
        } catch (Exception e) {
            return 0;
        }
    }

    private List<PlayerQuest> questsLocked(String name, String status, int limit) throws SQLException {
        String sql = "SELECT id, quest_id, template_id, progress, required, status, deadline_at FROM player_quests "
                + "WHERE player_name = ? " + (status == null ? "" : "AND status = ? ")
                + "ORDER BY id DESC LIMIT ?";
        List<PlayerQuest> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            int idx = 1;
            ps.setString(idx++, name);
            if (status != null) {
                ps.setString(idx++, status);
            }
            ps.setInt(idx, Math.max(1, Math.min(limit, 50)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    QuestTemplate t = templates.get(rs.getString(3));
                    if (t == null) {
                        continue;
                    }
                    out.add(new PlayerQuest(rs.getLong(1), rs.getString(2), t,
                            rs.getInt(4), rs.getInt(5), rs.getString(6), rs.getLong(7)));
                }
            }
        }
        return out;
    }

    /** Admin: xoa tien do quest cua 1 nguoi (co xac nhan o lenh). */
    public void resetPlayer(String playerName) {
        String name = NameKey.of(playerName);
        db.async("quest.reset", () -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM player_quests WHERE player_name = ?"); PreparedStatement ps2 =
                         db.connection().prepareStatement(
                                 "DELETE FROM daily_quest_takes WHERE player_name = ?")) {
                ps.setString(1, name);
                ps.executeUpdate();
                ps2.setString(1, name);
                ps2.executeUpdate();
                LOGGER.info("[RankQuest] da reset nhiem vu cua {}", name);
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi reset quest: {}", e.toString());
            }
        });
    }

    /** Xoa rotation cu (giu lai N ngay). */
    public void pruneHistory() {
        db.async("quest.prune", () -> {
            String cutoff = LocalDate.now(ZONE).minusDays(Math.max(0, templates.settings().rotationDays()) + 14L).toString();
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM daily_quests WHERE day < ?"); PreparedStatement ps2 =
                         db.connection().prepareStatement(
                                 "DELETE FROM quest_rotation_history WHERE day < ?")) {
                ps.setString(1, cutoff);
                ps.executeUpdate();
                ps2.setString(1, cutoff);
                ps2.executeUpdate();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi don dep rotation: {}", e.toString());
            }
        });
    }
}
