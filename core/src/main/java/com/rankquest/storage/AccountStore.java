package com.rankquest.storage;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.AccountType;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Kho tai khoan tap trung: vi nguoi choi va quy may chu dung lai API cu
 * (points_balance / server_bank) de tuong thich, cac tai khoan khac nam trong
 * bang core_accounts.
 *
 * <p>Moi method ghi deu chay trong transaction cua caller (khong commit).</p>
 */
public final class AccountStore {

    private final DatabaseManager db;
    private final EconomyManager economy;
    private final ServerBankManager bank;

    public AccountStore(DatabaseManager db, EconomyManager economy, ServerBankManager bank) {
        this.db = db;
        this.economy = economy;
        this.bank = bank;
    }

    /** So du hien tai - CHI goi tren thread DB. */
    public BigDecimal read(Connection conn, AccountRef ref) throws SQLException {
        return switch (ref.type()) {
            case PLAYER_WALLET -> economy.balanceDecimalDirect(ref.id());
            case SERVER_TREASURY -> bank.balanceDecimalDirect();
            case BANK_ACCOUNT, TAX_TREASURY, SYSTEM_ACCOUNT -> readAccount(conn, ref);
        };
    }

    /** Doc so du tu server thread (dung cho lenh/GUI). */
    public BigDecimal readSync(AccountRef ref) {
        try {
            return read(db.connection(), ref);
        } catch (SQLException e) {
            return BigDecimal.ZERO;
        }
    }

    /**
     * Cong/tru tai khoan trong transaction cua caller.
     *
     * @return so du moi, hoac null neu khong du tien / vi pham rang buoc
     */
    public BigDecimal applyDelta(Connection conn, AccountRef ref, BigDecimal delta, String reason,
                                 String idempotencyKey, String actor) throws SQLException {
        if (delta == null) {
            throw new IllegalArgumentException("delta null");
        }
        return switch (ref.type()) {
            case PLAYER_WALLET -> economy.applyDecimalWithinTransaction(conn, ref.id(), delta, reason,
                    idempotencyKey, actor);
            case SERVER_TREASURY -> {
                ServerBankManager.DecimalResult result = bank.adjustWithinTransaction(conn, delta, reason,
                        idempotencyKey, actor);
                yield result.ok() ? result.balance() : null;
            }
            case BANK_ACCOUNT, TAX_TREASURY, SYSTEM_ACCOUNT -> writeAccountDelta(conn, ref, delta);
        };
    }

    // ---------------- core_accounts ----------------

    private BigDecimal readAccount(Connection conn, AccountRef ref) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT balance_decimal FROM core_accounts WHERE account_id = ?")) {
            ps.setString(1, ref.id());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return BigDecimal.ZERO;
                }
                String text = rs.getString(1);
                return text == null || text.isBlank() ? BigDecimal.ZERO : new BigDecimal(text);
            }
        }
    }

    private BigDecimal writeAccountDelta(Connection conn, AccountRef ref, BigDecimal delta)
            throws SQLException {
        BigDecimal before = readAccount(conn, ref);
        BigDecimal after = before.add(delta);
        if (after.signum() < 0) {
            return null;
        }
        long now = System.currentTimeMillis();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO core_accounts(account_id, account_type, owner, currency, balance_decimal, "
                        + "created_at, updated_at) VALUES (?,?,?,?,?,?,?) "
                        + "ON CONFLICT(account_id) DO UPDATE SET balance_decimal = excluded.balance_decimal, "
                        + "updated_at = excluded.updated_at")) {
            ps.setString(1, ref.id());
            ps.setString(2, ref.type().name());
            if (ref.type() == AccountType.BANK_ACCOUNT) {
                ps.setString(3, ref.ownerName());
            } else {
                ps.setNull(3, java.sql.Types.VARCHAR);
            }
            ps.setString(4, "point");
            ps.setString(5, after.toPlainString());
            ps.setLong(6, now);
            ps.setLong(7, now);
            ps.executeUpdate();
        }
        return after;
    }
}
