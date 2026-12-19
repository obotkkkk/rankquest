package com.rankquest.economy;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Kinh te Point. Moi thay doi so du di qua day (SPEC.md muc 4).
 *
 * - Mot transaction SQLite cho moi thay doi (doc - kiem - ghi), chay tren thread DB.
 * - Khong cho so du am.
 * - Idempotency key: cung key chi ap dung mot lan (chong double-click / retry).
 * - Ghi lich su: transactions + economy_history.
 * - Server thread khong query DB: cac ham *Async chay tren thread DB roi quay ve server thread.
 */
public final class EconomyManager {

    public record TxInfo(String player, int amount, int balanceAfter, long createdAt) {}

    /** Ket qua mot lan doi so du. */
    public record Result(boolean ok, int balance, String error) {

        public static Result ok(int balance) {
            return new Result(true, balance, null);
        }
        public static Result fail(int balance, String error) {
            return new Result(false, balance, error);
        }
    }

    /** Kết quả giao dịch Point thập phân, giữ chính xác BigDecimal. */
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

    public EconomyManager(DatabaseManager db) {
        this.db = db;
    }

    // ---------------- doc ----------------

    /** Doc so du, xep hang tren thread DB (an toan tu server thread hoac test). */
    public int balanceSync(String playerName) {
        String key = NameKey.of(playerName);
        try {
            return db.sync(() -> balanceDirect(key));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong doc duoc so du cua {}: {}", key, e.toString());
            return 0;
        }
    }

    /** Số dư Point thập phân chính xác (dữ liệu TEXT BigDecimal). */
    public BigDecimal balanceDecimalSync(String playerName) {
        String key = NameKey.of(playerName);
        try {
            return db.sync(() -> readDecimalBalance(db.connection(), key));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong doc duoc số dư thập phân của {}: {}", key, e.toString());
            return BigDecimal.ZERO;
        }
    }

    public void balanceDecimalAsync(String playerName, Consumer<BigDecimal> callback) {
        String key = NameKey.of(playerName);
        if (!db.isReady()) {
            onServerThread(() -> callback.accept(BigDecimal.ZERO));
            return;
        }
        db.async("economy.balance.decimal", () -> {
            BigDecimal[] holder = {BigDecimal.ZERO};
            try {
                holder[0] = readDecimalBalance(db.connection(), key);
            } catch (SQLException e) {
                holder[0] = BigDecimal.ZERO;
            }
            final BigDecimal finalBalance = holder[0];
            onServerThread(() -> callback.accept(finalBalance));
        });
    }

    /** Doc so du bat dong bo, callback chay tren server thread. */
    public void balanceAsync(String playerName, Consumer<Integer> callback) {
        String key = NameKey.of(playerName);
        if (!db.isReady()) {
            onServerThread(() -> callback.accept(0));
            return;
        }
        db.async("economy.balance", () -> {
            int balance = balanceDirect(key);
            onServerThread(() -> callback.accept(balance));
        });
    }

    private int balanceDirect(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return 0;
        }
        try {
            return readBalance(db.connection(), key);
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong doc duoc so du cua {}: {}", key, e.toString());
            return 0;
        }
    }

    // ---------------- ghi (dong bo, tu dong xep hang) ----------------

    public Result addSync(String playerName, int amount, String reason, String idemKey, String actor) {
        return serialized(() -> applyDirect(playerName, amount, reason, idemKey, actor));
    }

    public Result subtractSync(String playerName, int amount, String reason, String idemKey, String actor) {
        final int safeAmount = amount == Integer.MIN_VALUE ? Integer.MAX_VALUE : Math.abs(amount);
        return serialized(() -> applyDirect(playerName, -safeAmount, reason, idemKey, actor));
    }

    /** amount duong = cong, am = tru. */
    public Result applySync(String playerName, int amount, String reason, String idemKey, String actor) {
        return serialized(() -> applyDirect(playerName, amount, reason, idemKey, actor));
    }

    public Result setSync(String playerName, int value, String reason, String idemKey, String actor) {
        return serialized(() -> setDirect(playerName, value, reason, idemKey, actor));
    }

    public DecimalResult addDecimalSync(String playerName, BigDecimal amount, String reason,
                                        String idemKey, String actor) {
        BigDecimal normalized = PointAmount.normalize(amount);
        try {
            return db.sync(() -> applyDecimalDirect(playerName, normalized, reason, idemKey, actor));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] giao dịch Point thập phân lỗi: {}", e.toString());
            return DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
        }
    }

    public void addDecimalAsync(String playerName, BigDecimal amount, String reason,
                                String idemKey, String actor, Consumer<DecimalResult> callback) {
        runDecimalAsync("economy.add.decimal",
                () -> applyDecimalDirect(playerName, PointAmount.normalize(amount), reason, idemKey, actor),
                callback);
    }

    public DecimalResult subtractDecimalSync(String playerName, BigDecimal amount, String reason,
                                             String idemKey, String actor) {
        BigDecimal safe = PointAmount.normalize(amount);
        try {
            return db.sync(() -> {
                BigDecimal current = readDecimalBalance(db.connection(), NameKey.of(playerName));
                if (current.compareTo(safe) < 0) {
                    return DecimalResult.fail(current, "Số dư không đủ");
                }
                return setDecimalDirect(NameKey.of(playerName), current.subtract(safe),
                        reason, idemKey, actor);
            });
        } catch (Exception e) {
            return DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
        }
    }

    public DecimalResult setDecimalSync(String playerName, BigDecimal value, String reason,
                                        String idemKey, String actor) {
        return serializedDecimal(() -> setDecimalDirect(playerName, PointAmount.normalize(value),
                reason, idemKey, actor));
    }

    /**
     * Chuyen Point giua 2 nguoi choi: 1 transaction cho ca 2 ben (khong the "trừ xong moi cong").
     * Tra ve so du moi cua nguoi gui.
     */
    public Result transferSync(String fromName, String toName, int amount, String reason, String actor) {
        return serialized(() -> transferDirect(fromName, toName, amount, reason, actor));
    }

    public void transferAsync(String fromName, String toName, int amount, String reason, String actor,
                              Consumer<Result> callback) {
        runAsync("economy.transfer", () -> transferDirect(fromName, toName, amount, reason, actor), callback);
    }

    public void transferDecimalAsync(String fromName, String toName, BigDecimal amount, String reason,
                                     String actor, Consumer<DecimalResult> callback) {
        runDecimalAsync("economy.transfer.decimal",
                () -> transferDecimalDirect(fromName, toName, PointAmount.normalize(amount), reason, actor),
                callback);
    }

    private DecimalResult transferDecimalDirect(String fromName, String toName, BigDecimal amount,
                                                String reason, String actor) {
        String from = NameKey.of(fromName);
        String to = NameKey.of(toName);
        if (from.isEmpty() || to.isEmpty()) {
            return DecimalResult.fail(BigDecimal.ZERO, "Tên người chơi không hợp lệ");
        }
        if (amount.signum() <= 0) {
            return DecimalResult.fail(readDecimalBalanceSafe(from), "Số Point phải lớn hơn 0");
        }
        Connection conn = db.connection();
        boolean oldAutoCommit = true;
        try {
            oldAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            BigDecimal fromBefore = readDecimalBalance(conn, from);
            if (fromBefore.compareTo(amount) < 0) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return DecimalResult.fail(fromBefore, "Số dư không đủ");
            }
            BigDecimal fromAfter = fromBefore.subtract(amount);
            BigDecimal toBefore = readDecimalBalance(conn, to);
            BigDecimal toAfter = toBefore.add(amount);
            long now = System.currentTimeMillis() / 1000L;
            touchPlayer(conn, from, now);
            touchPlayer(conn, to, now);
            upsertDecimalBalance(conn, from, fromAfter, now);
            upsertDecimalBalance(conn, to, toAfter, now);

            String idemFrom = "pay:" + from + "->" + to + ":" + amount.toPlainString();
            String idemTo = "pay:" + to + "<-" + from + ":" + amount.toPlainString();
            insertDecimalTransaction(conn, from, amount.negate(), fromAfter, reason, idemFrom, now, actor);
            insertDecimalTransaction(conn, to, amount, toAfter, reason, idemTo, now, actor);
            conn.commit();
            restoreAutoCommitAfterCommit(conn, oldAutoCommit);
            return DecimalResult.ok(fromAfter);
        } catch (SQLException | ArithmeticException e) {
            rollbackAndRestore(conn, oldAutoCommit);
            LOGGER.error("[RankQuest] loi chuyển Point thập phân: {}", e.toString());
            return DecimalResult.fail(readDecimalBalanceSafe(from), "Lỗi cơ sở dữ liệu");
        }
    }

    private Result transferDirect(String fromName, String toName, int amount, String reason, String actor) {
        String from = NameKey.of(fromName);
        String to = NameKey.of(toName);
        if (from.isEmpty() || to.isEmpty()) {
            return Result.fail(0, "Tên người chơi không hợp lệ");
        }
        if (from.equals(to)) {
            return Result.fail(readBalanceSafe(from), "Không thể tự chuyển Point cho chính mình");
        }
        if (amount <= 0) {
            return Result.fail(readBalanceSafe(from), "Số Point phải lớn hơn 0");
        }

        Connection conn = db.connection();
        boolean oldAutoCommit = true;
        try {
            oldAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            BigDecimal fromBalanceDec = readDecimalBalance(conn, from);
            BigDecimal amountDec = BigDecimal.valueOf(amount);
            if (fromBalanceDec.compareTo(amountDec) < 0) {
                conn.rollback();
                conn.setAutoCommit(oldAutoCommit);
                int fromLegacy = fromBalanceDec.setScale(0, RoundingMode.DOWN).intValue();
                return Result.fail(fromLegacy, "Số dư không đủ (hiện có "
                        + PointAmount.format(fromBalanceDec) + " Point)");
            }

            BigDecimal toBalanceDec = readDecimalBalance(conn, to);
            BigDecimal fromAfterDec = fromBalanceDec.subtract(amountDec);
            BigDecimal toAfterDec = toBalanceDec.add(amountDec);
            BigDecimal max = BigDecimal.valueOf(Integer.MAX_VALUE);
            if (toAfterDec.compareTo(max) > 0 || fromAfterDec.compareTo(max) > 0) {
                rollbackAndRestore(conn, oldAutoCommit);
                int fromLegacy = fromBalanceDec.setScale(0, RoundingMode.DOWN).intValue();
                return Result.fail(fromLegacy, "Số dư Point vượt quá giới hạn");
            }
            int fromAfter = fromAfterDec.setScale(0, RoundingMode.DOWN).intValueExact();
            int toAfter = toAfterDec.setScale(0, RoundingMode.DOWN).intValueExact();
            long now = System.currentTimeMillis() / 1000L;

            touchPlayer(conn, from, now);
            touchPlayer(conn, to, now);
            upsertDecimalBalance(conn, from, fromAfterDec, now);
            upsertDecimalBalance(conn, to, toAfterDec, now);
            insertTransaction(conn, from, -amount, fromAfter, reason, null, now);
            insertTransaction(conn, to, amount, toAfter, reason, null, now);
            insertHistory(conn, from, -amount, fromAfter, reason, actor, now);
            insertHistory(conn, to, amount, toAfter, reason, actor, now);

            conn.commit();
            restoreAutoCommitAfterCommit(conn, oldAutoCommit);
            return Result.ok(fromAfter);
        } catch (SQLException e) {
            rollbackAndRestore(conn, oldAutoCommit);
            LOGGER.error("[RankQuest] loi chuyen Point {} -> {}: {}", from, to, e.toString());
            return Result.fail(readBalanceSafe(from), "Lỗi cơ sở dữ liệu, giao dịch đã huỷ");
        }
    }

    /**
     * CHI GOI TREN THREAD DB (vd. tu QuestManager ben trong db.async) - khong tu xep hang
     * de tranh deadlock voi executor 1 thread.
     */
    /** Doc so du tren thread DB (khong xep hang) - dung trong cac tac vu db.async. */
    public int balanceSyncOnDbThread(String playerName) {
        return readBalanceSafe(NameKey.of(playerName));
    }

    public Result addDirect(String playerName, int amount, String reason, String idemKey, String actor) {
        return applyDirect(playerName, amount, reason, idemKey, actor);
    }

    /** Doc so du tren thread DB (khong xep hang lai) - dung cho TransactionService. */
    public BigDecimal balanceDecimalDirect(String playerName) {
        try {
            return readDecimalBalance(db.connection(), NameKey.of(playerName));
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong doc duoc so du cua {}: {}", playerName, e.toString());
            return BigDecimal.ZERO;
        }
    }

    /**
     * Ghi vi nguoi choi trong transaction cua caller (KHONG commit, KHONG xep hang).
     * Dung boi TransactionService de giu du lieu diem tap trung trong EconomyManager.
     *
     * @param delta so du thay doi (duong = cong, am = tru)
     * @return so du moi, hoac null neu so du am / loi idempotency
     */
    public BigDecimal applyDecimalWithinTransaction(Connection conn, String playerName, BigDecimal delta,
                                                    String reason, String idemKey, String actor)
            throws SQLException {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("ten nguoi choi khong hop le");
        }
        if (delta == null) {
            throw new IllegalArgumentException("delta khong duoc null");
        }
        // Cho phep delta am (tru tien) - PointAmount.normalize chi dung cho so duong.
        BigDecimal change = delta.stripTrailingZeros();
        if (idemKey != null && !idemKey.isBlank()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT player_name, amount_decimal FROM transactions WHERE idempotency_key=?")) {
                ps.setString(1, idemKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String existingPlayer = rs.getString(1);
                        String existingAmount = rs.getString(2);
                        if (!key.equals(existingPlayer) || (existingAmount != null
                                && new BigDecimal(existingAmount).compareTo(change) != 0)) {
                            return null; // key dung cho giao dich khac
                        }
                        return readDecimalBalance(conn, key); // da ap dung truoc do
                    }
                }
            }
        }
        BigDecimal before = readDecimalBalance(conn, key);
        BigDecimal after = before.add(change);
        if (after.signum() < 0) {
            return null;
        }
        long now = System.currentTimeMillis() / 1000L;
        touchPlayer(conn, key, now);
        upsertDecimalBalance(conn, key, after, now);
        insertDecimalTransaction(conn, key, change, after, reason, idemKey, now, actor);
        return after;
    }

    /** Tru toi da bang so du hien co (dung cho phat quest): khong bao gio am. */
    public Result subtractUpToDirect(String playerName, int amount, String reason, String idemKey, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty() || amount <= 0) {
            return Result.ok(readBalanceSafe(key));
        }
        int balance = readBalanceSafe(key);
        int delta = Math.min(amount, balance);
        if (delta <= 0) {
            return Result.ok(balance);
        }
        return applyDirect(key, -delta, reason, idemKey, actor);
    }

    /** Nguoi choi nay da tung vao server chua (co trong bang players). */
    public boolean hasPlayed(String playerName) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return false;
        }
        try {
            return db.sync(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT 1 FROM players WHERE player_name = ?")) {
                    ps.setString(1, key);
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next();
                    }
                }
            });
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Nguoi choi da tung vao server chua - bat dong bo tren thread DB, callback ve server thread.
     * Tra ve true neu da len lich callback (hoac tra ngay), false neu DB chua san sang.
     */
    public boolean hasPlayedAsync(String playerName, java.util.function.Consumer<Boolean> callback) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            callback.accept(false);
            return true;
        }
        if (!db.isReady()) {
            return false;
        }
        db.async("economy.hasPlayed", () -> {
            boolean played = true;
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT 1 FROM players WHERE player_name = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    played = rs.next();
                }
            } catch (SQLException e) {
                LOGGER.warn("[RankQuest] loi kiem tra hasPlayed '{}': {}", key, e.toString());
                played = false;
            }
            final boolean result = played;
            var server = RankQuestAPI.server();
            if (server != null) {
                server.execute(() -> callback.accept(result));
            } else {
                callback.accept(result);
            }
        });
        return true;
    }

    private Result serialized(Supplier<Result> work) {
        try {
            return db.sync(work::get);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] giao dich Point bi loi: {}", e.toString());
            return Result.fail(0, "Lỗi cơ sở dữ liệu, giao dịch đã huỷ");
        }
    }

    private DecimalResult serializedDecimal(Supplier<DecimalResult> work) {
        try {
            return db.sync(work::get);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] giao dich Point thập phân lỗi: {}", e.toString());
            return DecimalResult.fail(BigDecimal.ZERO, "Lỗi cơ sở dữ liệu");
        }
    }

    // ---------------- ghi (chay tren thread DB) ----------------

    private DecimalResult applyDecimalDirect(String playerName, BigDecimal amount, String reason,
                                             String idemKey, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return DecimalResult.fail(BigDecimal.ZERO, "Tên người chơi không hợp lệ");
        }
        BigDecimal delta = PointAmount.normalize(amount);
        if (idemKey != null && !idemKey.isBlank()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT player_name, amount_decimal, balance_after_decimal "
                            + "FROM transactions WHERE idempotency_key=?")) {
                ps.setString(1, idemKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String existingPlayer = rs.getString(1);
                        String existingAmount = rs.getString(2);
                        if (!existingPlayer.equals(key) ||
                                (existingAmount != null && new BigDecimal(existingAmount).compareTo(delta) != 0)) {
                            return DecimalResult.fail(readDecimalBalanceSafe(key),
                                    "Idempotency key đã thuộc giao dịch khác");
                        }
                        return DecimalResult.ok(readDecimalBalanceSafe(key));
                    }
                }
            } catch (SQLException e) {
                return DecimalResult.fail(readDecimalBalanceSafe(key), "Lỗi cơ sở dữ liệu");
            }
        }
        return setDecimalDirect(key, readDecimalBalanceSafe(key).add(delta), reason, idemKey, actor);
    }

    private DecimalResult setDecimalDirect(String playerName, BigDecimal value, String reason,
                                           String idemKey, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return DecimalResult.fail(BigDecimal.ZERO, "Tên người chơi không hợp lệ");
        }
        BigDecimal normalized;
        try {
            normalized = PointAmount.normalize(value);
        } catch (IllegalArgumentException e) {
            return DecimalResult.fail(readDecimalBalanceSafe(key), e.getMessage());
        }

        Connection conn = db.connection();
        boolean oldAutoCommit = true;
        try {
            oldAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            BigDecimal current = readDecimalBalance(conn, key);
            BigDecimal delta = normalized.subtract(current);
            int legacyAfter = normalized.setScale(0, RoundingMode.DOWN).intValueExact();
            long now = System.currentTimeMillis() / 1000L;

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) "
                            + "VALUES(?,?,?,?) ON CONFLICT(player_name) DO UPDATE SET "
                            + "balance=excluded.balance,balance_decimal=excluded.balance_decimal,"
                            + "updated_at=excluded.updated_at")) {
                ps.setString(1, key);
                ps.setInt(2, legacyAfter);
                ps.setString(3, normalized.toPlainString());
                ps.setLong(4, now);
                ps.executeUpdate();
            }
            touchPlayer(conn, key, now);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO transactions(player_name,amount,balance_after,reason,idempotency_key,"
                            + "created_at,amount_decimal,balance_after_decimal) "
                            + "VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, key);
                ps.setInt(2, delta.setScale(0, RoundingMode.DOWN).intValueExact());
                ps.setInt(3, legacyAfter);
                ps.setString(4, reason == null ? "unknown" : reason);
                if (idemKey == null || idemKey.isBlank()) ps.setNull(5, java.sql.Types.VARCHAR);
                else ps.setString(5, idemKey);
                ps.setLong(6, now);
                ps.setString(7, delta.toPlainString());
                ps.setString(8, normalized.toPlainString());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO economy_history(player_name,delta,balance_after,reason,actor,"
                            + "created_at,delta_decimal,balance_after_decimal) VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, key);
                ps.setInt(2, delta.setScale(0, RoundingMode.DOWN).intValueExact());
                ps.setInt(3, legacyAfter);
                ps.setString(4, reason == null ? "unknown" : reason);
                if (actor == null) ps.setNull(5, java.sql.Types.VARCHAR);
                else ps.setString(5, actor);
                ps.setLong(6, now);
                ps.setString(7, delta.toPlainString());
                ps.setString(8, normalized.toPlainString());
                ps.executeUpdate();
            }
            conn.commit();
            restoreAutoCommitAfterCommit(conn, oldAutoCommit);
            return DecimalResult.ok(normalized);
        } catch (SQLException | ArithmeticException e) {
            rollbackAndRestore(conn, oldAutoCommit);
            LOGGER.error("[RankQuest] lỗi giao dịch Point thập phân: {}", e.toString());
            return DecimalResult.fail(readDecimalBalanceSafe(key), "Lỗi cơ sở dữ liệu");
        }
    }

    private Result applyDirect(String playerName, int amount, String reason, String idemKey, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return Result.fail(0, "Tên người chơi không hợp lệ");
        }
        if (amount == 0) {
            return Result.ok(readBalanceSafe(key));
        }
        return writeLocked(key, amount, false, reason, idemKey, actor);
    }

    private Result setDirect(String playerName, int value, String reason, String idemKey, String actor) {
        String key = NameKey.of(playerName);
        if (key.isEmpty()) {
            return Result.fail(0, "Tên người chơi không hợp lệ");
        }
        if (value < 0) {
            return Result.fail(readBalanceSafe(key), "Số Point không được âm");
        }
        return writeLocked(key, value, true, reason, idemKey, actor);
    }

    /** Chi doc tren thread DB. */
    public Optional<TxInfo> findTransaction(String idemKey) {
        if (idemKey == null || idemKey.isBlank()) {
            return Optional.empty();
        }
        try {
            return db.sync(() -> findTransactionDirect(idemKey));
        } catch (Exception e) {
            LOGGER.warn("[RankQuest] khong doc duoc transaction idempotency '{}': {}", idemKey, e.toString());
            return Optional.empty();
        }
    }

    private Optional<TxInfo> findTransactionDirect(String idemKey) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT player_name, amount, balance_after, created_at "
                        + "FROM transactions WHERE idempotency_key=?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new TxInfo(rs.getString(1), rs.getInt(2),
                        rs.getInt(3), rs.getLong(4)));
            }
        }
    }

    private int readBalanceSafe(String key) {
        try {
            return readBalance(db.connection(), key);
        } catch (SQLException e) {
            return 0;
        }
    }

    /**
     * Ghi trong 1 transaction. absolute=true: value la so du moi; false: value la delta.
     * Chi duoc goi tren thread DB.
     */
    private Result writeLocked(String key, int value, boolean absolute, String reason,
                               String idemKey, String actor) {
        Connection conn = db.connection();
        boolean oldAutoCommit = true;
        try {
            oldAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            if (idemKey != null && !idemKey.isBlank()) {
                TxInfo existing = findTransactionByIdemKey(conn, idemKey);
                if (existing != null) {
                    conn.rollback();
                    restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                    boolean conflict = !existing.player().equals(key)
                            || (absolute ? existing.balanceAfter() != value : existing.amount() != value);
                    if (conflict) {
                        String message = "Idempotency key da thuoc giao dich khac";
                        if (RankQuestAPI.isReady() && RankQuestAPI.config().strictIdempotency()) {
                            return Result.fail(readBalanceSafe(key), message);
                        }
                        LOGGER.warn("[RankQuest] {}: key={}, player={}, amount/amountExpected={}",
                                message, idemKey, existing.player(), existing.amount());
                        return Result.ok(readBalance(conn, key));
                    }
                    return Result.ok(readBalance(conn, key));
                }
            }

            BigDecimal currentDec = readDecimalBalance(conn, key);
            int current = currentDec.setScale(0, RoundingMode.DOWN).intValueExact();
            BigDecimal afterDec = absolute
                    ? BigDecimal.valueOf(value)
                    : currentDec.add(BigDecimal.valueOf(value));
            if (afterDec.signum() < 0) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return Result.fail(current, "Số dư không đủ (hiện có "
                        + PointAmount.format(currentDec) + " Point)");
            }
            if (afterDec.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return Result.fail(current, "Số dư Point vượt quá giới hạn");
            }
            int after = afterDec.setScale(0, RoundingMode.DOWN).intValueExact();

            long now = System.currentTimeMillis() / 1000L;
            int delta = after - current;
            touchPlayer(conn, key, now);
            upsertDecimalBalance(conn, key, afterDec, now);
            insertTransaction(conn, key, delta, after, reason, idemKey, now);
            insertHistory(conn, key, delta, after, reason, actor, now);

            conn.commit();
            restoreAutoCommitAfterCommit(conn, oldAutoCommit);
            return Result.ok(after);
        } catch (SQLException e) {
            rollbackAndRestore(conn, oldAutoCommit);
            LOGGER.error("[RankQuest] loi giao dich Point ({}): {}", key, e.toString());
            return Result.fail(readBalanceSafe(key), "Lỗi cơ sở dữ liệu, giao dịch đã huỷ");
        }
    }

    // ---------------- SQL ----------------

    private static TxInfo findTransactionByIdemKey(Connection conn, String idemKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT player_name, amount, balance_after, created_at "
                        + "FROM transactions WHERE idempotency_key = ?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next()
                        ? new TxInfo(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getLong(4))
                        : null;
            }
        }
    }

    private static int readBalance(Connection conn, String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT balance FROM points_balance WHERE player_name = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static BigDecimal readDecimalBalance(Connection conn, String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT balance_decimal FROM points_balance WHERE player_name = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return BigDecimal.ZERO;
                }
                String text = rs.getString(1);
                return text == null || text.isBlank()
                        ? BigDecimal.ZERO
                        : new BigDecimal(text).stripTrailingZeros();
            }
        }
    }

    private BigDecimal readDecimalBalanceSafe(String key) {
        try {
            return readDecimalBalance(db.connection(), key);
        } catch (SQLException e) {
            return BigDecimal.ZERO;
        }
    }

    private static void restoreAutoCommitAfterCommit(Connection conn, boolean oldAutoCommit) {
        try {
            conn.setAutoCommit(oldAutoCommit);
        } catch (SQLException e) {
            LOGGER.warn("[RankQuest] da commit giao dich nhung khong khoi phuc autoCommit={}: {}",
                    oldAutoCommit, e.toString());
        }
    }

    private static void restoreAutoCommitAfterRollback(Connection conn, boolean oldAutoCommit) {
        try {
            conn.setAutoCommit(oldAutoCommit);
        } catch (SQLException e) {
            LOGGER.warn("[RankQuest] da rollback giao dich nhung khong khoi phuc autoCommit={}: {}",
                    oldAutoCommit, e.toString());
        }
    }

    private static void rollbackAndRestore(Connection conn, boolean oldAutoCommit) {
        try {
            conn.rollback();
        } catch (SQLException ignored) {
            // du lieu da duoc xu ly; autoCommit van can khoi phuc
        }
        restoreAutoCommitAfterRollback(conn, oldAutoCommit);
    }

    private static void touchPlayer(Connection conn, String key, long now) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO players(player_name, first_seen, last_seen) VALUES (?, ?, ?) "
                        + "ON CONFLICT(player_name) DO UPDATE SET last_seen = excluded.last_seen")) {
            ps.setString(1, key);
            ps.setLong(2, now);
            ps.setLong(3, now);
            ps.executeUpdate();
        }
    }

    private static void upsertBalance(Connection conn, String key, int balance, long now) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO points_balance(player_name, balance, balance_decimal, updated_at) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT(player_name) DO UPDATE SET "
                        + "balance = excluded.balance, balance_decimal = excluded.balance_decimal, "
                        + "updated_at = excluded.updated_at")) {
            ps.setString(1, key);
            ps.setInt(2, balance);
            ps.setString(3, String.valueOf(balance));
            ps.setLong(4, now);
            ps.executeUpdate();
        }
    }

    private static void upsertDecimalBalance(Connection conn, String key, BigDecimal balance,
                                             long now) throws SQLException {
        int legacy = balance.setScale(0, RoundingMode.DOWN).intValueExact();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) "
                        + "VALUES(?,?,?,?) ON CONFLICT(player_name) DO UPDATE SET "
                        + "balance=excluded.balance,balance_decimal=excluded.balance_decimal,"
                        + "updated_at=excluded.updated_at")) {
            ps.setString(1, key);
            ps.setInt(2, legacy);
            ps.setString(3, balance.toPlainString());
            ps.setLong(4, now);
            ps.executeUpdate();
        }
    }

    private static void insertDecimalTransaction(Connection conn, String key, BigDecimal delta,
                                                 BigDecimal after, String reason, String idemKey,
                                                 long now, String actor) throws SQLException {
        int legacyDelta = delta.setScale(0, RoundingMode.DOWN).intValueExact();
        int legacyAfter = after.setScale(0, RoundingMode.DOWN).intValueExact();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO transactions(player_name,amount,balance_after,reason,idempotency_key,"
                        + "created_at,amount_decimal,balance_after_decimal) "
                        + "VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1, key);
            ps.setInt(2, legacyDelta);
            ps.setInt(3, legacyAfter);
            ps.setString(4, reason == null ? "unknown" : reason);
            ps.setString(5, idemKey);
            ps.setLong(6, now);
            ps.setString(7, delta.toPlainString());
            ps.setString(8, after.toPlainString());
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO economy_history(player_name,delta,balance_after,reason,actor,"
                        + "created_at,delta_decimal,balance_after_decimal) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1, key);
            ps.setInt(2, legacyDelta);
            ps.setInt(3, legacyAfter);
            ps.setString(4, reason == null ? "unknown" : reason);
            if (actor == null) ps.setNull(5, java.sql.Types.VARCHAR);
            else ps.setString(5, actor);
            ps.setLong(6, now);
            ps.setString(7, delta.toPlainString());
            ps.setString(8, after.toPlainString());
            ps.executeUpdate();
        }
    }

    private static void insertTransaction(Connection conn, String key, int delta, int after,
                                          String reason, String idemKey, long now) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO transactions(player_name, amount, balance_after, reason, idempotency_key, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, key);
            ps.setInt(2, delta);
            ps.setInt(3, after);
            ps.setString(4, reason == null ? "unknown" : reason);
            if (idemKey == null || idemKey.isBlank()) {
                ps.setNull(5, java.sql.Types.VARCHAR);
            } else {
                ps.setString(5, idemKey);
            }
            ps.setLong(6, now);
            ps.executeUpdate();
        }
    }

    private static void insertHistory(Connection conn, String key, int delta, int after,
                                      String reason, String actor, long now) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO economy_history(player_name, delta, balance_after, reason, actor, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, key);
            ps.setInt(2, delta);
            ps.setInt(3, after);
            ps.setString(4, reason == null ? "unknown" : reason);
            ps.setString(5, actor);
            ps.setLong(6, now);
            ps.executeUpdate();
        }
    }

    // ---------------- async wrapper ----------------

    public void addAsync(String playerName, int amount, String reason, String idemKey, String actor,
                         Consumer<Result> callback) {
        runAsync("economy.add", () -> applyDirect(playerName, amount, reason, idemKey, actor), callback);
    }

    public void subtractAsync(String playerName, int amount, String reason, String idemKey, String actor,
                              Consumer<Result> callback) {
        int safeAmount = amount == Integer.MIN_VALUE ? Integer.MAX_VALUE : Math.abs(amount);
        runAsync("economy.subtract", () -> applyDirect(playerName, -safeAmount, reason, idemKey, actor),
                callback);
    }

    public void setAsync(String playerName, int value, String reason, String idemKey, String actor,
                         Consumer<Result> callback) {
        runAsync("economy.set", () -> setDirect(playerName, value, reason, idemKey, actor), callback);
    }

    private void runAsync(String task, Supplier<Result> work, Consumer<Result> callback) {
        if (!db.isReady()) {
            onServerThread(() -> callback.accept(Result.fail(0, "DB chưa sẵn sàng")));
            return;
        }
        db.async(task, () -> {
            Result result = work.get();
            onServerThread(() -> callback.accept(result));
        });
    }

    private void runDecimalAsync(String task, Supplier<DecimalResult> work,
                                 Consumer<DecimalResult> callback) {
        if (!db.isReady()) {
            onServerThread(() -> callback.accept(DecimalResult.fail(BigDecimal.ZERO, "DB chưa sẵn sàng")));
            return;
        }
        db.async(task, () -> {
            DecimalResult result = work.get();
            onServerThread(() -> callback.accept(result));
        });
    }

    private static void onServerThread(Runnable action) {
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(action);
        } else {
            action.run();
        }
    }

    // ---------------- lich su ----------------

    /** N dong lich su gan nhat (amount|balance_after|reason|time). */
    public List<String> historySync(String playerName, int limit) {
        String key = NameKey.of(playerName);
        try {
            return db.sync(() -> historyDirect(key, limit));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong doc duoc lich su Point: {}", e.toString());
            return List.of();
        }
    }

    private List<String> historyDirect(String key, int limit) {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT amount, balance_after, reason, created_at FROM transactions "
                        + "WHERE player_name = ? ORDER BY id DESC LIMIT ?")) {
            ps.setString(1, key);
            ps.setInt(2, Math.max(1, Math.min(limit, 50)));
            List<String> rows = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(rs.getInt(1) + "|" + rs.getInt(2) + "|" + rs.getString(3) + "|" + rs.getLong(4));
                }
            }
            return rows;
        } catch (SQLException e) {
            LOGGER.error("[RankQuest] khong doc duoc lich su Point: {}", e.toString());
            return List.of();
        }
    }
}
