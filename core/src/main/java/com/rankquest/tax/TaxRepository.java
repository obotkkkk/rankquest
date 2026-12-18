package com.rankquest.tax;

import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.TaxHistoryRow;
import com.rankquest.api.tax.TaxMode;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxSide;
import com.rankquest.api.tax.TaxStats;
import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Luu thay doi thue luc chay, mien thue, lich su thu thue va cau hinh mo rong vao SQLite.
 * Doc/ghi CHI tren thread DB (tru cac ham sync cua lop goi).
 */
public final class TaxRepository {

    private final DatabaseManager db;

    public TaxRepository(DatabaseManager db) {
        this.db = db;
    }

    // ---------------- override luc chay ----------------

    /** Doc cac override (file config da bi ghi de). */
    public Map<String, TaxPolicy> loadOverrides() throws SQLException {
        return loadOverrides(db.connection());
    }

    public Map<String, TaxPolicy> loadOverrides(Connection conn) throws SQLException {
        Map<String, TaxPolicy> out = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT category, enabled, mode, rate, fixed_tax, min_tax, max_tax, tax_side, "
                        + "per_item, minimum_amount FROM core_tax_overrides");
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
                BigDecimal minimum = dec(rs.getString(10));
                out.put(category, new TaxPolicy(enabled, mode, rate, fixed, min, max, perItem, side,
                        minimum));
            }
        }
        return out;
    }

    public void saveOverride(String category, TaxPolicy policy, String actor) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO core_tax_overrides(category, enabled, mode, rate, fixed_tax, min_tax, "
                        + "max_tax, tax_side, per_item, minimum_amount, updated_at, updated_by) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT(category) DO UPDATE SET enabled = excluded.enabled, "
                        + "mode = excluded.mode, rate = excluded.rate, fixed_tax = excluded.fixed_tax, "
                        + "min_tax = excluded.min_tax, max_tax = excluded.max_tax, "
                        + "tax_side = excluded.tax_side, per_item = excluded.per_item, "
                        + "minimum_amount = excluded.minimum_amount, "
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
            ps.setString(10, policy.minimumAmount().toPlainString());
            ps.setLong(11, System.currentTimeMillis());
            ps.setString(12, actor);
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

    // ---------------- mien thue ----------------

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

    // ---------------- cau hinh mo rong (routing, pet tax, TNCN) ----------------

    public Map<String, String> loadSettings() throws SQLException {
        Map<String, String> out = new LinkedHashMap<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT key, value FROM core_tax_settings");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getString(2));
            }
        }
        return out;
    }

    public void saveSetting(String key, String value, String actor) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO core_tax_settings(key, value, updated_at, updated_by) VALUES (?,?,?,?) "
                        + "ON CONFLICT(key) DO UPDATE SET value = excluded.value, "
                        + "updated_at = excluded.updated_at, updated_by = excluded.updated_by")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.setLong(3, System.currentTimeMillis());
            ps.setString(4, actor);
            ps.executeUpdate();
        }
    }

    // ---------------- lich su thue ----------------

    /** Ghi mot dong lich su thue (CHI thread DB, trong transaction dang mo). */
    public void insertTaxRow(Connection conn, String transactionId, String category,
                             String playerName, String incomeSource, BigDecimal baseAmount,
                             BigDecimal rate, BigDecimal originalTax, BigDecimal reduction,
                             BigDecimal finalTax, boolean exempt, String exemptionReason,
                             BigDecimal serverBank, BigDecimal burn, List<String> modifiers,
                             String accountKey, long createdAt) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_tax_history(transaction_id, category, base_amount_decimal, rate, "
                        + "tax_amount_decimal, exempt, exemption_reason, account_key, created_at, "
                        + "original_tax_decimal, reduction_decimal, bank_decimal, burn_decimal, "
                        + "modifier_sources, income_source, player_name) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, transactionId);
            ps.setString(2, category);
            ps.setString(3, plain(baseAmount));
            ps.setString(4, rate == null ? null : rate.toPlainString());
            ps.setString(5, plain(finalTax));
            ps.setInt(6, exempt ? 1 : 0);
            ps.setString(7, exemptionReason);
            ps.setString(8, accountKey);
            ps.setLong(9, createdAt);
            ps.setString(10, plain(originalTax));
            ps.setString(11, plain(reduction));
            ps.setString(12, plain(serverBank));
            ps.setString(13, plain(burn));
            ps.setString(14, join(modifiers));
            ps.setString(15, incomeSource == null ? IncomeSource.NONE : incomeSource);
            ps.setString(16, playerName);
            ps.executeUpdate();
        }
    }

    /** Ghi mot dong thue khong gan giao dich (vd TNCN dinh ky). */
    public void insertTaxRow(String category, String playerName, String incomeSource,
                             BigDecimal baseAmount, BigDecimal rate, BigDecimal originalTax,
                             BigDecimal reduction, BigDecimal finalTax, BigDecimal serverBank,
                             BigDecimal burn, List<String> modifiers, long createdAt) throws SQLException {
        insertTaxRow(db.connection(), null, category, playerName, incomeSource, baseAmount, rate,
                originalTax, reduction, finalTax, false, null, serverBank, burn, modifiers,
                playerName, createdAt);
    }

    public TaxStats stats(String playerName, int days) throws SQLException {
        long since = System.currentTimeMillis() - Math.max(1, days) * 86_400_000L;
        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        BigDecimal[] totals = new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        BigDecimal[] routed = new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO};
        long entries = 0;
        String sql = "SELECT category, tax_amount_decimal, original_tax_decimal, reduction_decimal, "
                + "bank_decimal, burn_decimal FROM core_tax_history WHERE created_at >= ?"
                + (playerName == null ? "" : " AND player_name = ?");
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            ps.setLong(1, since);
            if (playerName != null) {
                ps.setString(2, playerName);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String category = rs.getString(1);
                    BigDecimal finalTax = dec(rs.getString(2));
                    BigDecimal original = dec(rs.getString(3));
                    BigDecimal reduction = dec(rs.getString(4));
                    BigDecimal bank = dec(rs.getString(5));
                    BigDecimal burn = dec(rs.getString(6));
                    if (finalTax.signum() <= 0 && original.signum() <= 0) {
                        continue;
                    }
                    entries++;
                    byCategory.merge(category, finalTax, BigDecimal::add);
                    totals[1] = totals[1].add(original);
                    totals[2] = totals[2].add(reduction);
                    totals[0] = totals[0].add(finalTax);
                    routed[0] = routed[0].add(bank);
                    routed[1] = routed[1].add(burn);
                }
            }
        }
        return new TaxStats(playerName == null ? "server" : playerName, days, entries,
                Map.copyOf(byCategory), totals[1], totals[2], totals[0], routed[0], routed[1]);
    }

    public List<TaxHistoryRow> recent(String playerName, int limit) throws SQLException {
        List<TaxHistoryRow> out = new ArrayList<>();
        String sql = "SELECT id, transaction_id, category, income_source, base_amount_decimal, "
                + "original_tax_decimal, reduction_decimal, tax_amount_decimal, bank_decimal, "
                + "burn_decimal, modifier_sources, created_at FROM core_tax_history WHERE "
                + "tax_amount_decimal IS NOT NULL"
                + (playerName == null ? "" : " AND player_name = ?")
                + " ORDER BY created_at DESC, id DESC LIMIT ?";
        try (PreparedStatement ps = db.connection().prepareStatement(sql)) {
            int index = 1;
            if (playerName != null) {
                ps.setString(index++, playerName);
            }
            ps.setInt(index, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TaxHistoryRow(String.valueOf(rs.getLong(1)), rs.getString(2),
                            rs.getString(3), rs.getString(4), dec(rs.getString(5)),
                            dec(rs.getString(6)), dec(rs.getString(7)), dec(rs.getString(8)),
                            dec(rs.getString(9)), dec(rs.getString(10)),
                            split(rs.getString(11)), rs.getLong(12)));
                }
            }
        }
        return out;
    }

    static String join(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join("\u0001", values);
    }

    static List<String> split(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split("\u0001"))
                .filter(value -> !value.isBlank())
                .toList();
    }

    public static BigDecimal dec(String raw) {
        if (raw == null || raw.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    static String plain(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).toPlainString();
    }
}
