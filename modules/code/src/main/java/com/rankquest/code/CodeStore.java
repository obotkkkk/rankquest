package com.rankquest.code;

import com.rankquest.api.RankQuestAPI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Kho dữ liệu code (SQLite qua DatabaseManager của Core) — mã + lượt nhận sống qua restart.
 *
 * <p>Bảng:</p>
 * <ul>
 *   <li>{@code code_rewards(code PK, creator, point, max_claims, items_snbt, created_at)}</li>
 *   <li>{@code code_claims(code, player_uuid PK cùng code, player_name, claimed_at)}</li>
 * </ul>
 */
public final class CodeStore {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** 1 mã code. */
    public record Reward(String code, String creator, long point, int maxClaims,
                         String itemsSnbt, long createdAt) {
    }

    public record Claim(String code, String playerUuid, String playerName, long claimedAt) {
    }

    private final com.rankquest.db.DatabaseManager db;

    public CodeStore(com.rankquest.db.DatabaseManager db) {
        this.db = db;
    }

    /** Tạo bảng nếu chưa có (idempotent, chạy lúc SERVER_STARTED). */
    public void migrate() {
        try {
            db.sync(() -> {
                try (Statement st = db.connection().createStatement()) {
                    st.executeUpdate("CREATE TABLE IF NOT EXISTS code_rewards ("
                            + "code TEXT PRIMARY KEY, creator TEXT NOT NULL, point INTEGER NOT NULL DEFAULT 0,"
                            + " max_claims INTEGER NOT NULL DEFAULT 0, items_snbt TEXT NOT NULL DEFAULT '',"
                            + " created_at INTEGER NOT NULL)");
                    st.executeUpdate("CREATE TABLE IF NOT EXISTS code_claims ("
                            + "code TEXT NOT NULL, player_uuid TEXT NOT NULL, player_name TEXT,"
                            + " claimed_at INTEGER NOT NULL, PRIMARY KEY (code, player_uuid))");
                }
                return null;
            });
            LOGGER.info("[Code] bảng code_rewards/code_claims sẵn sàng.");
        } catch (Exception e) {
            LOGGER.error("[Code] migration lỗi: {}", e.toString());
        }
    }

    /** Tạo mã (INSERT — trả false nếu trùng). Chạy trên thread DB. */
    public boolean insert(Reward r) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT INTO code_rewards(code, creator, point, max_claims, items_snbt, created_at)"
                            + " VALUES (?,?,?,?,?,?)")) {
                ps.setString(1, r.code());
                ps.setString(2, r.creator());
                ps.setLong(3, r.point());
                ps.setInt(4, r.maxClaims());
                ps.setString(5, r.itemsSnbt());
                ps.setLong(6, r.createdAt());
                return ps.executeUpdate() == 1;
            }
        });
    }

    public boolean delete(String code) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "DELETE FROM code_rewards WHERE code = ?")) {
                ps.setString(1, code);
                return ps.executeUpdate() == 1;
            }
        });
    }

    public Optional<Reward> find(String code) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT code, creator, point, max_claims, items_snbt, created_at"
                            + " FROM code_rewards WHERE code = ?")) {
                ps.setString(1, code);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new Reward(rs.getString(1), rs.getString(2), rs.getLong(3),
                            rs.getInt(4), rs.getString(5), rs.getLong(6)));
                }
            }
        });
    }

    /** Đã có ai nhận code này chưa (theo uuid). */
    public boolean hasClaimed(String code, String playerUuid) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT 1 FROM code_claims WHERE code = ? AND player_uuid = ?")) {
                ps.setString(1, code);
                ps.setString(2, playerUuid);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    public int claimCount(String code) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT COUNT(*) FROM code_claims WHERE code = ?")) {
                ps.setString(1, code);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    /** Ghi nhận lượt nhận — trả false nếu người này đã nhận (chống double-claim). */
    public boolean recordClaim(String code, String playerUuid, String playerName) throws Exception {
        return db.sync(() -> {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "INSERT OR IGNORE INTO code_claims(code, player_uuid, player_name, claimed_at)"
                            + " VALUES (?,?,?,?)")) {
                ps.setString(1, code);
                ps.setString(2, playerUuid);
                ps.setString(3, playerName);
                ps.setLong(4, System.currentTimeMillis());
                return ps.executeUpdate() == 1;
            }
        });
    }

    /** Danh sách mã (admin /rq code list). */
    public List<Reward> listAll() throws Exception {
        return db.sync(() -> {
            List<Reward> out = new ArrayList<>();
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT code, creator, point, max_claims, items_snbt, created_at"
                            + " FROM code_rewards ORDER BY created_at DESC")) {
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Reward(rs.getString(1), rs.getString(2), rs.getLong(3),
                                rs.getInt(4), rs.getString(5), rs.getLong(6)));
                    }
                }
            }
            return out;
        });
    }

    /** Số lượt đã nhận của từng mã (cho list). */
    public int countClaimsOf(String code) {
        try {
            return claimCount(code);
        } catch (Exception e) {
            return 0;
        }
    }
}
