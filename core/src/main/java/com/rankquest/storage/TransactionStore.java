package com.rankquest.storage;

import com.rankquest.api.economy.TransactionService;
import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/** Kho lich su giao dich tap trung (core_transactions + core_tax_history). */
public final class TransactionStore {

    private final DatabaseManager db;

    public TransactionStore(DatabaseManager db) {
        this.db = db;
    }

    /** Ghi mot dong giao dich day du (so du truoc/sau + thue chi tiet) - CHI thread DB. */
    public void insertFull(Connection conn, String id, String type, String taxCategory, String reason,
                           String sourceAccount, String targetAccount, BigDecimal amount,
                           BigDecimal tax, BigDecimal finalAmount, BigDecimal sourceBefore,
                           BigDecimal sourceAfter, BigDecimal targetBefore, BigDecimal targetAfter,
                           String currency, String idempotencyKey, String actor, String metadata,
                           long createdAt, BigDecimal taxOriginal, BigDecimal taxReduction,
                           BigDecimal taxBank, BigDecimal taxBurn, List<String> taxModifiers,
                           String incomeSource) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_transactions(id, type, tax_category, reason, source_account, "
                        + "target_account, amount_decimal, tax_decimal, final_amount_decimal, "
                        + "source_before_decimal, source_after_decimal, target_before_decimal, "
                        + "target_after_decimal, currency, idempotency_key, actor, metadata, created_at, "
                        + "tax_original_decimal, tax_reduction_decimal, tax_bank_decimal, "
                        + "tax_burn_decimal, tax_modifiers, income_source) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, type);
            ps.setString(3, taxCategory);
            ps.setString(4, reason);
            ps.setString(5, sourceAccount);
            ps.setString(6, targetAccount);
            ps.setString(7, amount.toPlainString());
            ps.setString(8, tax.toPlainString());
            ps.setString(9, finalAmount.toPlainString());
            ps.setString(10, sourceBefore == null ? null : sourceBefore.toPlainString());
            ps.setString(11, sourceAfter == null ? null : sourceAfter.toPlainString());
            ps.setString(12, targetBefore == null ? null : targetBefore.toPlainString());
            ps.setString(13, targetAfter == null ? null : targetAfter.toPlainString());
            ps.setString(14, currency);
            ps.setString(15, idempotencyKey);
            ps.setString(16, actor);
            ps.setString(17, metadata);
            ps.setLong(18, createdAt);
            ps.setString(19, plain(taxOriginal));
            ps.setString(20, plain(taxReduction));
            ps.setString(21, plain(taxBank));
            ps.setString(22, plain(taxBurn));
            ps.setString(23, join(taxModifiers));
            ps.setString(24, incomeSource);
            ps.executeUpdate();
        }
    }

    /** Tuong thich nguoc: khong co thong tin Pet/routing. */
    public void insertFull(Connection conn, String id, String type, String taxCategory, String reason,
                           String sourceAccount, String targetAccount, BigDecimal amount,
                           BigDecimal tax, BigDecimal finalAmount, BigDecimal sourceBefore,
                           BigDecimal sourceAfter, BigDecimal targetBefore, BigDecimal targetAfter,
                           String currency, String idempotencyKey, String actor, String metadata,
                           long createdAt) throws SQLException {
        insertFull(conn, id, type, taxCategory, reason, sourceAccount, targetAccount, amount, tax,
                finalAmount, sourceBefore, sourceAfter, targetBefore, targetAfter, currency,
                idempotencyKey, actor, metadata, createdAt, tax, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, List.of(), null);
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    private static String join(List<String> values) {
        return values == null || values.isEmpty() ? null : String.join("\u0001", values);
    }

    /** Tim ban ghi theo idempotency key - CHI thread DB. */
    public TransactionService.TransactionRecord findByIdempotencyKey(Connection conn, String key)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, type, tax_category, reason, source_account, target_account, amount_decimal, "
                        + "tax_decimal, final_amount_decimal, currency, idempotency_key, actor, metadata, "
                        + "created_at FROM core_transactions WHERE idempotency_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    public TransactionService.TransactionRecord find(Connection conn, String transactionId)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, type, tax_category, reason, source_account, target_account, amount_decimal, "
                        + "tax_decimal, final_amount_decimal, currency, idempotency_key, actor, metadata, "
                        + "created_at FROM core_transactions WHERE id = ?")) {
            ps.setString(1, transactionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    public List<TransactionService.TransactionRecord> list(Connection conn, String accountKey, int limit)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, type, tax_category, reason, source_account, target_account, amount_decimal, "
                        + "tax_decimal, final_amount_decimal, currency, idempotency_key, actor, metadata, "
                        + "created_at FROM core_transactions "
                        + "WHERE source_account = ? OR target_account = ? "
                        + "ORDER BY created_at DESC LIMIT ?")) {
            ps.setString(1, accountKey);
            ps.setString(2, accountKey);
            ps.setInt(3, Math.max(1, Math.min(500, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                List<TransactionService.TransactionRecord> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(read(rs));
                }
                return out;
            }
        }
    }

    /** Ghi lich su thue (core_tax_history). */
    public void insertTax(Connection conn, String transactionId, String category, BigDecimal baseAmount,
                          BigDecimal rate, BigDecimal taxAmount, boolean exempt, String exemptionReason,
                          String accountKey, long createdAt) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_tax_history(transaction_id, category, base_amount_decimal, rate, "
                        + "tax_amount_decimal, exempt, exemption_reason, account_key, created_at) "
                        + "VALUES (?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, transactionId);
            ps.setString(2, category);
            ps.setString(3, baseAmount.toPlainString());
            ps.setString(4, rate.toPlainString());
            ps.setString(5, taxAmount.toPlainString());
            ps.setInt(6, exempt ? 1 : 0);
            ps.setString(7, exemptionReason);
            ps.setString(8, accountKey);
            ps.setLong(9, createdAt);
            ps.executeUpdate();
        }
    }

    /** Ghi lich su thue day du (co Pet + phan bo) - CHI thread DB. */
    public void insertTaxDetailed(Connection conn, String transactionId, String category,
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
            ps.setString(3, baseAmount.toPlainString());
            ps.setString(4, rate.toPlainString());
            ps.setString(5, finalTax.toPlainString());
            ps.setInt(6, exempt ? 1 : 0);
            ps.setString(7, exemptionReason);
            ps.setString(8, accountKey);
            ps.setLong(9, createdAt);
            ps.setString(10, originalTax.toPlainString());
            ps.setString(11, reduction.toPlainString());
            ps.setString(12, serverBank.toPlainString());
            ps.setString(13, burn.toPlainString());
            ps.setString(14, join(modifiers));
            ps.setString(15, incomeSource);
            ps.setString(16, playerName);
            ps.executeUpdate();
        }
    }

    private static TransactionService.TransactionRecord read(ResultSet rs) throws SQLException {
        return new TransactionService.TransactionRecord(
                rs.getString(1),
                rs.getString(2),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                new BigDecimal(rs.getString(7)),
                new BigDecimal(rs.getString(8)),
                new BigDecimal(rs.getString(9)),
                rs.getString(10),
                rs.getString(11),
                rs.getString(12),
                rs.getString(13),
                rs.getLong(14));
    }
}
