package com.rankquest.tax;

import com.rankquest.api.tax.TaxMode;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxSide;
import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Luu thay doi thue luc chay + danh sach mien thue vao SQLite.
 * Doc/ghi CHI tren thread DB (tru cac ham sync cua lop goi).
 */
public final class TaxRepository {

    private final DatabaseManager db;

    public TaxRepository(DatabaseManager db) {
        this.db = db;
    }

    /** Doc cac override (file config da bi ghi de). */
    public Map<String, TaxPolicy> loadOverrides() throws SQLException {
        Map<String, TaxPolicy> out = new LinkedHashMap<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT category, enabled, mode, rate, fixed_tax, min_tax, max_tax, tax_side, per_item "
                        + "FROM core_tax_overrides");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String category = rs.getString(1);
                boolean enabled = rs.getInt(2) != 0;
                TaxMode mode = TaxMode.parse(rs.getString(3));
                BigDecimal rate = dec(rs.getString(4));
                BigDecimal fixed = dec(rs.getString(5));
                BigDecimal min = dec(rs.getString(6));
                BigDecimal max = dec(rs.getString(7));
                TaxSide side = TaxSide.parse(rs.getString(8));
                boolean perItem = rs.getInt(9) != 0;
                out.put(category, new TaxPolicy(enabled, mode, rate, fixed, min, max, perItem, side));
            }
        }
        return out;
    }

    public void saveOverride(String category, TaxPolicy policy, String actor) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO core_tax_overrides(category, enabled, mode, rate, fixed_tax, min_tax, "
                        + "max_tax, tax_side, per_item, updated_at, updated_by) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT(category) DO UPDATE SET enabled = excluded.enabled, "
                        + "mode = excluded.mode, rate = excluded.rate, fixed_tax = excluded.fixed_tax, "
                        + "min_tax = excluded.min_tax, max_tax = excluded.max_tax, "
                        + "tax_side = excluded.tax_side, per_item = excluded.per_item, "
                        + "updated_at = excluded.updated_at, updated_by = excluded.updated_by")) {
            ps.setString(1, category);
            ps.setInt(2, policy.enabled() ? 1 : 0);
            ps.setString(3, policy.mode().name().toLowerCase(java.util.Locale.ROOT));
            ps.setString(4, policy.rate().toPlainString());
            ps.setString(5, policy.fixed().toPlainString());
            ps.setString(6, policy.minTax().toPlainString());
            ps.setString(7, policy.maxTax().toPlainString());
            ps.setString(8, policy.side().name().toLowerCase(java.util.Locale.ROOT));
            ps.setInt(9, policy.perItem() ? 1 : 0);
            ps.setLong(10, System.currentTimeMillis());
            ps.setString(11, actor);
            ps.executeUpdate();
        }
    }

    public void deleteOverride(String category) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "DELETE FROM core_tax_overrides WHERE category = ?")) {
            ps.setString(1, category);
            ps.executeUpdate();
        }
    }

    public Set<String> loadExemptions(String scope) throws SQLException {
        Set<String> out = new LinkedHashSet<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT value FROM core_tax_exemptions WHERE scope = ? ORDER BY value")) {
            ps.setString(1, scope);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1));
                }
            }
        }
        return out;
    }

    public void addExemption(String scope, String value) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO core_tax_exemptions(scope, value, created_at) VALUES (?,?,?)")) {
            ps.setString(1, scope);
            ps.setString(2, value);
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    public void removeExemption(String scope, String value) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "DELETE FROM core_tax_exemptions WHERE scope = ? AND value = ?")) {
            ps.setString(1, scope);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    private static BigDecimal dec(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(raw);
            return value.signum() < 0 ? BigDecimal.ZERO : value;
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
