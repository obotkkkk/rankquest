package com.rankquest.tax;

import com.rankquest.api.tax.IncomeTaxRecord;
import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Luu lich su thu TNCN dinh ky (core_income_tax) + trang thai ky theo tung nguoi choi
 * (core_income_tax_state). CHI dung tren thread DB.
 */
public final class IncomeTaxRepository {

    private final DatabaseManager db;

    public IncomeTaxRepository(DatabaseManager db) {
        this.db = db;
    }

    public record State(String playerName, long firstSeenAt, long lastPeriod, Long lastCollectedAt) {
    }

    public State state(Connection conn, String playerName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT player_name, first_seen_at, last_period, last_collected_at "
                        + "FROM core_income_tax_state WHERE player_name = ?")) {
            ps.setString(1, playerName);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long lastCollected = rs.getLong(4);
                return new State(rs.getString(1), rs.getLong(2), rs.getLong(3),
                        rs.wasNull() ? null : lastCollected);
            }
        }
    }

    public void saveState(Connection conn, String playerName, long firstSeenAt, long lastPeriod,
                          Long lastCollectedAt) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_income_tax_state(player_name, first_seen_at, last_period, "
                        + "last_collected_at) VALUES (?,?,?,?) "
                        + "ON CONFLICT(player_name) DO UPDATE SET last_period = excluded.last_period, "
                        + "last_collected_at = excluded.last_collected_at")) {
            ps.setString(1, playerName);
            ps.setLong(2, firstSeenAt);
            ps.setLong(3, lastPeriod);
            if (lastCollectedAt == null) {
                ps.setNull(4, java.sql.Types.INTEGER);
            } else {
                ps.setLong(4, lastCollectedAt);
            }
            ps.executeUpdate();
        }
    }

    /** Ghi mot lan thu; tra ve false neu ky do da thu (idempotent theo period_index). */
    public boolean insert(Connection conn, IncomeTaxRecord record, long periodIndex,
                          String transactionId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO core_income_tax(collection_id, player_name, period_index, "
                        + "period_start, period_end, assessed_at, base_balance_decimal, "
                        + "original_tax_decimal, reduction_decimal, final_tax_decimal, "
                        + "balance_after_decimal, modifier_sources, brackets, transaction_id) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, record.collectionId());
            ps.setString(2, record.playerName());
            ps.setLong(3, periodIndex);
            ps.setLong(4, record.periodStart());
            ps.setLong(5, record.periodEnd());
            ps.setLong(6, record.assessedAt());
            ps.setString(7, record.baseBalance().toPlainString());
            ps.setString(8, record.originalTax().toPlainString());
            ps.setString(9, record.reduction().toPlainString());
            ps.setString(10, record.finalTax().toPlainString());
            ps.setString(11, record.balanceAfter().toPlainString());
            ps.setString(12, TaxRepository.join(record.modifierSources()));
            ps.setString(13, record.brackets());
            ps.setString(14, transactionId);
            return ps.executeUpdate() > 0;
        }
    }

    public List<IncomeTaxRecord> list(Connection conn, String playerName, int limit)
            throws SQLException {
        List<IncomeTaxRecord> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT collection_id, player_name, period_start, period_end, assessed_at, "
                        + "base_balance_decimal, original_tax_decimal, reduction_decimal, "
                        + "final_tax_decimal, balance_after_decimal, modifier_sources, brackets "
                        + "FROM core_income_tax WHERE player_name = ? "
                        + "ORDER BY assessed_at DESC, period_index DESC LIMIT ?")) {
            ps.setString(1, playerName);
            ps.setInt(2, Math.max(1, Math.min(200, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        return out;
    }

    public List<IncomeTaxRecord> listAll(Connection conn, int limit) throws SQLException {
        List<IncomeTaxRecord> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT collection_id, player_name, period_start, period_end, assessed_at, "
                        + "base_balance_decimal, original_tax_decimal, reduction_decimal, "
                        + "final_tax_decimal, balance_after_decimal, modifier_sources, brackets "
                        + "FROM core_income_tax ORDER BY assessed_at DESC, period_index DESC LIMIT ?")) {
            ps.setInt(1, Math.max(1, Math.min(200, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        return out;
    }

    public int count(Connection conn, String playerName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM core_income_tax WHERE player_name = ?")) {
            ps.setString(1, playerName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public BigDecimal totalCollected(Connection conn, String playerName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT final_tax_decimal FROM core_income_tax WHERE player_name = ?")) {
            ps.setString(1, playerName);
            try (ResultSet rs = ps.executeQuery()) {
                BigDecimal sum = BigDecimal.ZERO;
                while (rs.next()) {
                    sum = sum.add(TaxRepository.dec(rs.getString(1)));
                }
                return sum;
            }
        }
    }

    private static IncomeTaxRecord read(ResultSet rs) throws SQLException {
        return new IncomeTaxRecord(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), TaxRepository.dec(rs.getString(6)), TaxRepository.dec(rs.getString(7)),
                TaxRepository.dec(rs.getString(8)), TaxRepository.dec(rs.getString(9)),
                TaxRepository.dec(rs.getString(10)), TaxRepository.split(rs.getString(11)),
                rs.getString(12));
    }
}
