package com.rankquest.veso;

import com.rankquest.db.DatabaseManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Random;

/**
 * Lop truy cap SQLite cua module ve so (dung chung connection cua core qua DatabaseManager).
 *
 * <p>Hai bang:</p>
 * <ul>
 *   <li>{@code veso_daily} - ngay ({@code yyyy-MM-dd}) va day 7 vat pham muc tieu; luu lai de
 *       khoi dong lai server khong sinh lai muc tieu.</li>
 *   <li>{@code veso_tickets} - ve da phat hanh: 7 vat pham an, bitmask da cao, da nhan thuong
 *       hay chua. Vat pham an duoc sinh ngay luc mua nen khong the reroll bang thao tac GUI.</li>
 * </ul>
 */
public final class VesoRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Mot ngay: day + 7 vat pham muc tieu. */
    public record Day(String day, String[] targets, long createdAt) {
    }

    /** Mot ve: 7 vat pham an, bitmask da cao, trang thai nhan thuong. */
    public record Ticket(String ticketId, String ownerUuid, String ownerName, String day,
                         String[] items, int revealedMask, boolean claimed, long createdAt) {
    }

    private final DatabaseManager db;

    public VesoRepository(DatabaseManager db) {
        this.db = db;
    }

    // ---------------- schema ----------------

    public void ensureSchemaSync() {
        try {
            db.sync(() -> {
                ensureSchemaDirect();
                return null;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] veso: khong tao duoc bang ({})", e.toString());
        }
    }

    /** CREATE TABLE IF NOT EXISTS - idempotent, chay duoc ca trong test. */
    public void ensureSchemaDirect() throws SQLException {
        try (Statement st = db.connection().createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS veso_daily (
                        day          TEXT PRIMARY KEY,
                        target_items TEXT NOT NULL,
                        created_at   INTEGER NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS veso_tickets (
                        ticket_id     TEXT PRIMARY KEY,
                        owner_uuid    TEXT NOT NULL,
                        owner_name    TEXT NOT NULL COLLATE NOCASE,
                        day           TEXT NOT NULL,
                        target_items  TEXT NOT NULL,
                        revealed_mask INTEGER NOT NULL DEFAULT 0,
                        claimed       INTEGER NOT NULL DEFAULT 0,
                        created_at    INTEGER NOT NULL
                    )
                    """);
            st.execute("CREATE INDEX IF NOT EXISTS idx_veso_ticket_owner "
                    + "ON veso_tickets(owner_name, day)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_veso_ticket_uuid "
                    + "ON veso_tickets(owner_uuid, day)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_veso_ticket_day "
                    + "ON veso_tickets(day, claimed)");
        }
    }

    // ---------------- muc tieu ngay ----------------

    /**
     * Lay muc tieu cua {@code day}; chua co thi sinh 7 item ngau nhien va ghi luon.
     * Goi trong thread DB.
     */
    public Day dayDirect(String day, Random random) throws SQLException {
        Day existing = findDayDirect(day);
        if (existing != null) {
            return existing;
        }
        String[] targets = VesoItems.roll(random);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO veso_daily(day, target_items, created_at) VALUES (?,?,?)")) {
            ps.setString(1, day);
            ps.setString(2, VesoMath.join(targets));
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
        Day stored = findDayDirect(day);
        if (stored == null) {
            // Truong hop hy huu: ghi bi bo qua nhung cung khong doc lai duoc.
            throw new SQLException("khong ghi duoc muc tieu ngay " + day);
        }
        return stored;
    }

    /** Ghi de day muc tieu cua mot ngay (admin reroll); tra ve ban ghi vua ghi. */
    public Day replaceDayDirect(String day, String[] targets) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR REPLACE INTO veso_daily(day, target_items, created_at) VALUES (?,?,?)")) {
            ps.setString(1, day);
            ps.setString(2, VesoMath.join(targets));
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
        return findDayDirect(day);
    }

    public Day findDayDirect(String day) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT day, target_items, created_at FROM veso_daily WHERE day = ?")) {
            ps.setString(1, day);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new Day(rs.getString(1), VesoMath.split(rs.getString(2)), rs.getLong(3));
            }
        }
    }

    // ---------------- ve ----------------

    public void insertTicketDirect(Ticket ticket) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO veso_tickets(ticket_id, owner_uuid, owner_name, day, target_items, "
                        + "revealed_mask, claimed, created_at) VALUES (?,?,?,?,?,?,?,?)")) {
            ps.setString(1, ticket.ticketId());
            ps.setString(2, ticket.ownerUuid());
            ps.setString(3, ticket.ownerName());
            ps.setString(4, ticket.day());
            ps.setString(5, VesoMath.join(ticket.items()));
            ps.setInt(6, ticket.revealedMask());
            ps.setInt(7, ticket.claimed() ? 1 : 0);
            ps.setLong(8, ticket.createdAt());
            ps.executeUpdate();
        }
    }

    public Ticket findTicketDirect(String ticketId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT ticket_id, owner_uuid, owner_name, day, target_items, revealed_mask, "
                        + "claimed, created_at FROM veso_tickets WHERE ticket_id = ?")) {
            ps.setString(1, ticketId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readTicket(rs) : null;
            }
        }
    }

    /** Cap nhat bitmask da cao; tra ve so dong thay doi (0 = ve khong ton tai). */
    public int setMaskDirect(String ticketId, int mask) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE veso_tickets SET revealed_mask = ? WHERE ticket_id = ?")) {
            ps.setInt(1, mask & VesoMath.fullMask());
            ps.setString(2, ticketId);
            return ps.executeUpdate();
        }
    }

    /**
     * Danh dau da nhan thuong theo kieu atomic: chi 1 cau UPDATE co dieu kien
     * {@code claimed = 0}. Tra ve true neu chinh lan goi nay la lan dau (chong nhan 2 lan).
     */
    public boolean claimDirect(String ticketId, int mask) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE veso_tickets SET claimed = 1, revealed_mask = ? "
                        + "WHERE ticket_id = ? AND claimed = 0")) {
            ps.setInt(1, mask & VesoMath.fullMask());
            ps.setString(2, ticketId);
            return ps.executeUpdate() == 1;
        }
    }

    /** Cac ve con hieu luc (chua nhan thuong) cua mot ngay - dung de kiem tra/do so. */
    public int countTicketsDirect(String ownerUuid, String day) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM veso_tickets WHERE owner_uuid = ? AND day = ?")) {
            ps.setString(1, ownerUuid);
            ps.setString(2, day);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static Ticket readTicket(ResultSet rs) throws SQLException {
        return new Ticket(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                VesoMath.split(rs.getString(5)),
                rs.getInt(6),
                rs.getInt(7) != 0,
                rs.getLong(8));
    }
}
