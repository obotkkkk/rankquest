package com.rankquest.top;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Doc/ghi so lieu kill + khoi da dao, va lay bang xep hang. */
public final class TopStats {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** 1 dong trong bang xep hang. */
    public record Entry(String name, long value) {
    }

    private final DatabaseManager db;

    public TopStats(DatabaseManager db) {
        this.db = db;
    }

    public record Snapshot(Map<String, List<Entry>> tops, Map<String, String> holders) {
    }

    /** Đọc đủ TOP và holder trong một task DB duy nhất; callback chạy trên server thread. */
    public void snapshotAsync(java.util.function.Consumer<Snapshot> callback) {
        db.async("top.snapshot", () -> {
            try {
                Snapshot snapshot = captureSnapshot();
                var server = RankQuestAPI.server();
                if (server != null) {
                    server.execute(() -> callback.accept(snapshot));
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi doc snapshot top: {}", e.toString());
            }
        });
    }

    /**
     * Đọc snapshot và gọi callback ngay trên thread DB. Dùng khi callback cần ghi DB
     * đồng bộ (vd. cấp/thu rank top) mà không được block server thread.
     */
    public void snapshotOnDbThread(java.util.function.Consumer<Snapshot> callback) {
        db.async("top.snapshot", () -> {
            try {
                callback.accept(captureSnapshot());
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi doc snapshot top: {}", e.toString());
            } catch (RuntimeException e) {
                LOGGER.error("[RankQuest] loi xu ly snapshot top: {}", e.toString());
            }
        });
    }

    private Snapshot captureSnapshot() throws SQLException {
        Map<String, List<Entry>> tops = new ConcurrentHashMap<>();
        Map<String, String> holders = new ConcurrentHashMap<>();
        for (String category : List.of("point", "kill", "mine", "breed", "farm", "fish")) {
            tops.put(category, topOnDbThread(category, 3));
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT category, position, player_name FROM top_holders")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    holders.put(rs.getString(1) + ":" + rs.getInt(2), rs.getString(3));
                }
            }
        }
        return new Snapshot(Map.copyOf(tops), Map.copyOf(holders));
    }

    private List<Entry> topOnDbThread(String category, int limit) throws SQLException {
        int min = TopConfig.get().minFor(category);
        String sql = switch (category) {
            case "point" -> "SELECT player_name, balance AS v FROM points_balance ORDER BY v DESC, player_name LIMIT ?";
            case "kill" -> "SELECT player_name, kills AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "mine" -> "SELECT player_name, blocks_mined AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "breed" -> "SELECT player_name, breeds AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "farm" -> "SELECT player_name, crops AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "fish" -> "SELECT player_name, fish AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            default -> "SELECT player_name, blocks_mined AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
        };
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            ps.setInt(1, Math.max(limit * 3, 20));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String name = rs.getString(1);
                    long value = rs.getLong(2);
                    if (isBot(name) || value < min) {
                        continue;
                    }
                    out.add(new Entry(name, value));
                    if (out.size() >= limit) {
                        break;
                    }
                }
            }
        }
        return List.copyOf(out);
    }

    // ---------------- ghi so lieu ----------------

    public void addKill(String playerName) {
        add(playerName, 1, 0);
    }

    public void addBlocks(String playerName, int amount) {
        if (amount <= 0) {
            return;
        }
        add(playerName, 0, amount);
    }

    /** +1 moi con non sinh ra tu 2 con bo me. */
    public void addBreed(String playerName) {
        addColumn(playerName, "breeds");
    }

    /** +1 moi lan thu hoach nong san. */
    public void addCrop(String playerName) {
        addColumn(playerName, "crops");
    }

    /** +1 moi lan cau duoc do. */
    public void addFish(String playerName) {
        addColumn(playerName, "fish");
    }

    private void addColumn(String playerName, String column) {
        String name = NameKey.of(playerName);
        if (name.isEmpty()) {
            return;
        }
        db.async("top.stats." + column, () -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT INTO player_stats(player_name, kills, blocks_mined, breeds, crops, fish, updated_at) "
                            + "VALUES (?, 0, 0, 0, 0, 0, ?) "
                            + "ON CONFLICT(player_name) DO UPDATE SET " + column + " = " + column + " + 1, "
                            + "updated_at = excluded.updated_at")) {
                ps.setString(1, name);
                ps.setLong(2, System.currentTimeMillis() / 1000L);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi ghi thong ke {}: {}", column, e.toString());
            }
        });
    }

    private void add(String playerName, int kills, int blocks) {
        String name = NameKey.of(playerName);
        if (name.isEmpty()) {
            return;
        }
        db.async("top.stats", () -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT INTO player_stats(player_name, kills, blocks_mined, updated_at) "
                            + "VALUES (?, ?, ?, ?) "
                            + "ON CONFLICT(player_name) DO UPDATE SET "
                            + "kills = kills + excluded.kills, "
                            + "blocks_mined = blocks_mined + excluded.blocks_mined, "
                            + "updated_at = excluded.updated_at")) {
                ps.setString(1, name);
                ps.setInt(2, kills);
                ps.setInt(3, blocks);
                ps.setLong(4, System.currentTimeMillis() / 1000L);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi ghi thong ke: {}", e.toString());
            }
        });
    }

    // ---------------- bang xep hang ----------------

    /** Top N theo loai: point | kill | mine (bo qua bot). */
    public List<Entry> top(String category, int limit) {
        int min = TopConfig.get().minFor(category);
        String sql = switch (category) {
            case "point" -> "SELECT player_name, balance AS v FROM points_balance ORDER BY v DESC, player_name LIMIT ?";
            case "kill" -> "SELECT player_name, kills AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "mine" -> "SELECT player_name, blocks_mined AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "breed" -> "SELECT player_name, breeds AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "farm" -> "SELECT player_name, crops AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            case "fish" -> "SELECT player_name, fish AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
            default -> "SELECT player_name, blocks_mined AS v FROM player_stats ORDER BY v DESC, player_name LIMIT ?";
        };
        try {
            return db.sync(() -> {
                List<Entry> out = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
                    ps.setInt(1, Math.max(limit * 3, 20)); // lay rong roi loc bot
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String name = rs.getString(1);
                            long value = rs.getLong(2);
                            if (isBot(name) || value < min) {
                                continue;
                            }
                            out.add(new Entry(name, value));
                            if (out.size() >= limit) {
                                break;
                            }
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc top {}: {}", category, e.toString());
            return List.of();
        }
    }

    private static boolean isBot(String name) {
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------- tra cuu thuong ----------------

    public boolean awarded(String day, String category, int position) {
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT 1 FROM top_awards WHERE day = ? AND category = ? AND position = ?")) {
                    ps.setString(1, day);
                    ps.setString(2, category);
                    ps.setInt(3, position);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next();
                    }
                }
            });
        } catch (Exception e) {
            return false;
        }
    }

    public void recordAward(String day, String category, int position, String playerName, int points) {
        db.async("top.award", () -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT OR IGNORE INTO top_awards(day, category, position, player_name, points) "
                            + "VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, day);
                ps.setString(2, category);
                ps.setInt(3, position);
                ps.setString(4, playerName);
                ps.setInt(5, points);
                ps.executeUpdate();
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi ghi thuong top: {}", e.toString());
            }
        });
    }

    /** Nguoi dang giu vi tri (category, position). */
    public String holder(String category, int position) {
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT player_name FROM top_holders WHERE category = ? AND position = ?")) {
                    ps.setString(1, category);
                    ps.setInt(2, position);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getString(1) : null;
                    }
                }
            });
        } catch (Exception e) {
            return null;
        }
    }

    public void setHolder(String category, int position, String playerName) {
        db.async("top.holder", () -> {
            try {
                if (playerName == null) {
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "DELETE FROM top_holders WHERE category = ? AND position = ?")) {
                        ps.setString(1, category);
                        ps.setInt(2, position);
                        ps.executeUpdate();
                    }
                    return;
                }
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "INSERT INTO top_holders(category, position, player_name, updated_at) VALUES (?, ?, ?, ?) "
                                + "ON CONFLICT(category, position) DO UPDATE SET "
                                + "player_name = excluded.player_name, updated_at = excluded.updated_at")) {
                    ps.setString(1, category);
                    ps.setInt(2, position);
                    ps.setString(3, NameKey.of(playerName));
                    ps.setLong(4, System.currentTimeMillis() / 1000L);
                    ps.executeUpdate();
                }
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] loi cap nhat nguoi giu top: {}", e.toString());
            }
        });
    }
}
