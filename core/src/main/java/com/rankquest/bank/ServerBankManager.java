package com.rankquest.bank;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.function.Consumer;

/** Quỹ máy chủ dùng chung, mọi module phải đi qua lớp này. */
public final class ServerBankManager {

    public record DecimalResult(boolean ok, BigDecimal balance, String error) {
        public static DecimalResult ok(BigDecimal balance) {
            return new DecimalResult(true, balance, null);
        }

        public static DecimalResult fail(BigDecimal balance, String error) {
            return new DecimalResult(false, balance, error);
        }
    }

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");
    private final DatabaseManager db;

    public ServerBankManager(DatabaseManager db) {
        this.db = db;
    }

    public BigDecimal balanceDecimalSync() {
        try {
            return db.sync(() -> readDecimal(db.connection()));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] không đọc được quỹ máy chủ: {}", e.toString());
            return BigDecimal.ZERO;
        }
    }

    public void balanceDecimalAsync(Consumer<BigDecimal> callback) {
        if (!db.isReady()) {
            callback.accept(BigDecimal.ZERO);
            return;
        }
        db.async("server-bank.balance", () -> {
            BigDecimal balance = BigDecimal.ZERO;
            try {
                balance = readDecimal(db.connection());
            } catch (SQLException e) {
                LOGGER.error("[RankQuest] không đọc được quỹ máy chủ: {}", e.toString());
            }
            final BigDecimal value = balance;
            onServerThread(() -> callback.accept(value));
        });
    }

    public DecimalResult addDecimalSync(BigDecimal amount, String reason,
                                        String idemKey, String actor) {
        try {
            if (amount == null || amount.signum() < 0) {
                return DecimalResult.fail(balanceDecimalSync(), "Số Point thêm không được âm");
            }
            return adjustDecimalSync(amount, reason, idemKey, actor);
        } catch (RuntimeException e) {
            return DecimalResult.fail(balanceDecimalSync(), e.getMessage());
        }
    }

    public void addDecimalAsync(BigDecimal amount, String reason, String idemKey,
                                String actor, Consumer<DecimalResult> callback) {
        runAsync("server-bank.add", () -> adjustDecimalSync(amount, reason, idemKey, actor), callback);
    }

    public DecimalResult setDecimalSync(BigDecimal value, String reason,
                                        String idemKey, String actor) {
        final BigDecimal normalized;
        try {
            normalized = normalize(value);
        } catch (IllegalArgumentException e) {
            return DecimalResult.fail(balanceDecimalSync(), e.getMessage());
        }
        try {
            return db.sync(() -> setDirect(normalized, reason, idemKey, actor));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] đặt quỹ máy chủ lỗi: {}", e.toString());
            return DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
        }
    }

    public void setDecimalAsync(BigDecimal value, String reason, String idemKey,
                                String actor, Consumer<DecimalResult> callback) {
        runAsync("server-bank.set", () -> setDecimalSync(value, reason, idemKey, actor), callback);
    }

    /** Điều chỉnh quỹ: số dương cộng, số âm trừ. */
    public DecimalResult adjustDecimalSync(BigDecimal delta, String reason,
                                           String idemKey, String actor) {
        final BigDecimal normalized;
        try {
            normalized = normalizeAllowNegative(delta);
        } catch (IllegalArgumentException e) {
            return DecimalResult.fail(balanceDecimalSync(), e.getMessage());
        }
        try {
            return db.sync(() -> adjustDirect(normalized, reason, idemKey, actor));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] điều chỉnh quỹ máy chủ lỗi: {}", e.toString());
            return DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
        }
    }

    public DecimalResult adjustSync(BigDecimal delta, String reason,
                                    String idemKey, String actor) {
        return adjustDecimalSync(delta, reason, idemKey, actor);
    }

    public DecimalResult adjust(BigDecimal delta, String reason,
                                String idemKey, String actor) {
        return adjustDecimalSync(delta, reason, idemKey, actor);
    }

    private DecimalResult adjustDirect(BigDecimal delta, String reason,
                                       String idemKey, String actor) throws SQLException {
        Connection conn = db.connection();
        boolean outer = !conn.getAutoCommit();
        boolean old = conn.getAutoCommit();
        if (!outer) conn.setAutoCommit(false);
        try {
            if (idemKey != null && !idemKey.isBlank()) {
                BigDecimal replay = findReplay(conn, idemKey);
                if (replay != null) {
                    if (!outer) commitAndRestore(conn, old);
                    return DecimalResult.ok(replay);
                }
            }
            BigDecimal before = readDecimal(conn);
            BigDecimal after = before.add(delta);
            if (after.signum() < 0) {
                if (!outer) rollbackAndRestore(conn, old);
                return DecimalResult.fail(before, "Quỹ máy chủ không được âm");
            }
            validateLongBalance(after);
            write(conn, before, after, delta, reason, idemKey, actor, System.currentTimeMillis());
            if (!outer) commitAndRestore(conn, old);
            return DecimalResult.ok(after);
        } catch (ArithmeticException | SQLException e) {
            if (!outer) rollbackAndRestore(conn, old);
            return DecimalResult.fail(readDecimalSafe(), e instanceof SQLException
                    ? "Lỗi cơ sở dữ liệu" : "Quỹ máy chủ vượt quá giới hạn");
        }
    }

    /** Doc so du quy tren thread DB (khong xep hang lai). */
    public BigDecimal balanceDecimalDirect() {
        try {
            return readDecimal(db.connection());
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong doc duoc quy may chu: {}", e.toString());
            return BigDecimal.ZERO;
        }
    }

    /**
     * Dieu chinh quy trong transaction cua caller (KHONG commit, KHONG xep hang).
     * Dung boi TransactionService; tra ve null neu ket qua am hoac idempotency key dung lai.
     */
    public DecimalResult adjustWithinTransaction(Connection conn, BigDecimal delta, String reason,
                                                 String idemKey, String actor) throws SQLException {
        if (delta == null) {
            throw new IllegalArgumentException("delta khong duoc null");
        }
        if (idemKey != null && !idemKey.isBlank()) {
            BigDecimal replay = findReplay(conn, idemKey);
            if (replay != null) {
                return DecimalResult.ok(replay);
            }
        }
        BigDecimal before = readDecimal(conn);
        BigDecimal after = before.add(delta);
        if (after.signum() < 0) {
            return DecimalResult.fail(before, "Quy may chu khong du");
        }
        validateLongBalance(after);
        write(conn, before, after, delta, reason, idemKey, actor, System.currentTimeMillis());
        return DecimalResult.ok(after);
    }

    private DecimalResult setDirect(BigDecimal value, String reason,
                                    String idemKey, String actor) throws SQLException {
        Connection conn = db.connection();
        boolean outer = !conn.getAutoCommit();
        boolean old = conn.getAutoCommit();
        if (!outer) conn.setAutoCommit(false);
        try {
            if (idemKey != null && !idemKey.isBlank()) {
                BigDecimal replay = findReplay(conn, idemKey);
                if (replay != null) {
                    if (!outer) commitAndRestore(conn, old);
                    return DecimalResult.ok(replay);
                }
            }
            BigDecimal before = readDecimal(conn);
            validateLongBalance(value);
            write(conn, before, value, value.subtract(before), reason, idemKey, actor,
                    System.currentTimeMillis());
            if (!outer) commitAndRestore(conn, old);
            return DecimalResult.ok(value);
        } catch (ArithmeticException | SQLException e) {
            if (!outer) rollbackAndRestore(conn, old);
            return DecimalResult.fail(readDecimalSafe(), e instanceof SQLException
                    ? "Lỗi cơ sở dữ liệu" : "Quỹ máy chủ vượt quá giới hạn");
        }
    }

    private void write(Connection conn, BigDecimal before, BigDecimal after, BigDecimal delta,
                       String reason, String idemKey, String actor, long now) throws SQLException {
        long legacyBefore = decimalToLegacy(before);
        long legacyAfter = decimalToLegacy(after);
        long legacyDelta = decimalToLegacy(delta); // only used for validation-compatible log
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE server_bank SET balance_decimal=?,balance=?,updated_at=? WHERE id=1")) {
            ps.setString(1, after.toPlainString());
            ps.setLong(2, legacyAfter);
            ps.setLong(3, now);
            if (ps.executeUpdate() != 1) throw new SQLException("server_bank chưa sẵn sàng");
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO server_bank_transaction"
                        + "(idempotency_key,delta_decimal,balance_before_decimal,"
                        + "balance_after_decimal,reason,reference,actor,created_at)"
                        + "VALUES(?,?,?,?,?,?,?,?)")) {
            if (idemKey == null || idemKey.isBlank()) ps.setNull(1, java.sql.Types.VARCHAR);
            else ps.setString(1, idemKey);
            ps.setString(2, delta.toPlainString());
            ps.setString(3, before.toPlainString());
            ps.setString(4, after.toPlainString());
            ps.setString(5, reason == null ? "unknown" : reason);
            ps.setString(6, idemKey);
            if (actor == null) ps.setNull(7, java.sql.Types.VARCHAR);
            else ps.setString(7, actor);
            ps.setLong(8, now);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO server_bank_log"
                        + "(delta,balance_after,delta_decimal,balance_before_decimal,"
                        + "balance_after_decimal,reason,reference,actor,created_at)"
                        + "VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, delta.signum() >= 0 ? legacyDelta : legacyDelta);
            ps.setLong(2, legacyAfter);
            ps.setString(3, delta.toPlainString());
            ps.setString(4, before.toPlainString());
            ps.setString(5, after.toPlainString());
            ps.setString(6, reason == null ? "unknown" : reason);
            ps.setString(7, idemKey);
            if (actor == null) ps.setNull(8, java.sql.Types.VARCHAR);
            else ps.setString(8, actor);
            ps.setLong(9, now);
            ps.executeUpdate();
        }
    }

    private static BigDecimal readDecimal(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT balance_decimal FROM server_bank WHERE id=1")) {
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("server_bank chưa được khởi tạo");
                String text = rs.getString(1);
                return text == null || text.isBlank()
                        ? BigDecimal.ZERO : new BigDecimal(text).stripTrailingZeros();
            }
        }
    }

    private BigDecimal readDecimalSafe() {
        try {
            return readDecimal(db.connection());
        } catch (SQLException e) {
            return BigDecimal.ZERO;
        }
    }

    private static BigDecimal findReplay(Connection conn, String idemKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT balance_after_decimal FROM server_bank_transaction WHERE idempotency_key=?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new BigDecimal(rs.getString(1)).stripTrailingZeros() : null;
            }
        }
    }

    private static void validateLongBalance(BigDecimal value) {
        if (value.signum() < 0) throw new IllegalArgumentException("Quỹ máy chủ không được âm");
        if (value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
            throw new ArithmeticException("Quỹ máy chủ vượt quá giới hạn");
        }
    }

    private static long decimalToLegacy(BigDecimal value) {
        return value.setScale(0, RoundingMode.DOWN).longValueExact();
    }

    private static BigDecimal normalize(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO;
        if (value.signum() < 0) throw new IllegalArgumentException("Quỹ máy chủ không được âm");
        return value.stripTrailingZeros();
    }

    private static BigDecimal normalizeAllowNegative(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO;
        return value.stripTrailingZeros();
    }

    private void runAsync(String task, java.util.concurrent.Callable<DecimalResult> work,
                          Consumer<DecimalResult> callback) {
        if (!db.isReady()) {
            callback.accept(DecimalResult.fail(BigDecimal.ZERO, "DB chưa sẵn sàng"));
            return;
        }
        db.async(task, () -> {
            DecimalResult result;
            try {
                result = work.call();
            } catch (Exception e) {
                result = DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
            }
            DecimalResult finalResult = result;
            onServerThread(() -> callback.accept(finalResult));
        });
    }

    private static void commitAndRestore(Connection conn, boolean old) throws SQLException {
        conn.commit();
        conn.setAutoCommit(old);
    }

    private static void rollbackAndRestore(Connection conn, boolean old) {
        try { conn.rollback(); } catch (SQLException ignored) {}
        try { conn.setAutoCommit(old); } catch (SQLException ignored) {}
    }

    private static void onServerThread(Runnable action) {
        var server = RankQuestAPI.server();
        if (server != null) server.execute(action);
        else action.run();
    }
}
