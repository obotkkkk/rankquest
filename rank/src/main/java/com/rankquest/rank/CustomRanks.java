package com.rankquest.rank;

import com.rankquest.api.Perks;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Rank tu tao bang ve: luu trong bang custom_ranks (ten, mau, chi so).
 *
 * Dung lai: prefix + quyen loi khi rank dang duoc chon (player_active_rank tro toi "custom:...").
 */
public final class CustomRanks {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    public record CustomRank(String rankId, String owner, String display, String prefix,
                             String ticketId, Perks perks, long createdAt) {
    }

    private final DatabaseManager db;

    public CustomRanks(DatabaseManager db) {
        this.db = db;
    }

    /** Doc truc tiep - CHI goi trong luong DB. */
    public CustomRank direct(String rankId) throws SQLException {
        if (rankId == null || !(rankId.startsWith("custom:") || rankId.startsWith("top:"))) {
            return null;
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT rank_id, owner_name, display, prefix, ticket_id, quest_slots, cancel_per_day, "
                        + "reward_bonus_pct, created_at FROM custom_ranks WHERE rank_id = ?")) {
            ps.setString(1, rankId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new CustomRank(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5),
                        new Perks(rs.getInt(6), rs.getInt(7), rs.getInt(8)),
                        rs.getLong(9));
            }
        }
    }

    public CustomRank get(String rankId) {
        try {
            return db.sync(() -> direct(rankId));
        } catch (Exception e) {
            return null;
        }
    }

    public List<CustomRank> byOwner(String playerName) {
        String name = NameKey.of(playerName);
        try {
            return db.sync(() -> {
                List<CustomRank> out = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT rank_id, owner_name, display, prefix, ticket_id, quest_slots, cancel_per_day, "
                                + "reward_bonus_pct, created_at FROM custom_ranks "
                                + "WHERE owner_name = ? ORDER BY created_at DESC")) {
                    ps.setString(1, name);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(new CustomRank(rs.getString(1), rs.getString(2), rs.getString(3),
                                    rs.getString(4), rs.getString(5),
                                    new Perks(rs.getInt(6), rs.getInt(7), rs.getInt(8)), rs.getLong(9)));
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] loi doc rank tu tao: {}", e.toString());
            return List.of();
        }
    }

    /** Ghi 1 rank dac biet (vd. rank TOP) voi prefix + chi so cho truoc - CHI goi trong luong DB. */
    public void insertSpecialDirect(String owner, String rankId, String display, String prefix,
                                    String source, Perks perks) throws SQLException {
        long now = System.currentTimeMillis() / 1000L;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR REPLACE INTO custom_ranks(rank_id, owner_name, display, prefix, ticket_id, "
                        + "quest_slots, cancel_per_day, reward_bonus_pct, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, rankId);
            ps.setString(2, owner);
            ps.setString(3, display);
            ps.setString(4, prefix);
            ps.setString(5, source);
            ps.setInt(6, perks.questSlots());
            ps.setInt(7, perks.cancelPerDay());
            ps.setInt(8, perks.rewardBonusPct());
            ps.setLong(9, now);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                        + "VALUES (?, ?, ?, ?, 0, ?)")) {
            ps.setString(1, owner);
            ps.setString(2, rankId);
            ps.setString(3, source);
            ps.setString(4, display);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    /** Xoa 1 rank dac biet khoi kho - CHI goi trong luong DB. */
    public void deleteSpecialDirect(String owner, String rankId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "DELETE FROM custom_ranks WHERE rank_id = ? AND owner_name = ?")) {
            ps.setString(1, rankId);
            ps.setString(2, owner);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "DELETE FROM player_ranks WHERE rank_id = ? AND player_name = ?")) {
            ps.setString(1, rankId);
            ps.setString(2, owner);
            ps.executeUpdate();
        }
    }

    /** Ghi rank tu tao - CHI goi trong luong DB (kem ghi player_ranks). */
    public void insertDirect(String owner, String rankId, String display, TicketDef ticket)
            throws SQLException {
        long now = System.currentTimeMillis() / 1000L;
        String prefix = ticket.prefixFor(display);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR REPLACE INTO custom_ranks(rank_id, owner_name, display, prefix, ticket_id, "
                        + "quest_slots, cancel_per_day, reward_bonus_pct, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, rankId);
            ps.setString(2, owner);
            ps.setString(3, display);
            ps.setString(4, prefix);
            ps.setString(5, ticket.id());
            ps.setInt(6, ticket.questSlots());
            ps.setInt(7, ticket.cancelPerDay());
            ps.setInt(8, ticket.rewardBonusPct());
            ps.setLong(9, now);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO player_ranks(player_name, rank_id, source, name_override, price_paid, acquired_at) "
                        + "VALUES (?, ?, 'CUSTOM', ?, 0, ?)")) {
            ps.setString(1, owner);
            ps.setString(2, rankId);
            ps.setString(3, display);
            ps.setLong(4, now);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO player_active_rank(player_name, rank_id, updated_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT(player_name) DO UPDATE SET rank_id = excluded.rank_id, "
                        + "updated_at = excluded.updated_at")) {
            ps.setString(1, owner);
            ps.setString(2, rankId);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }
}
