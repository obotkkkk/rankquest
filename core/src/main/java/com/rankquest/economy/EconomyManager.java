package com.rankquest.economy;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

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

            int fromBalance = readBalance(conn, from);
            if (fromBalance < amount) {
                conn.rollback();
                conn.setAutoCommit(oldAutoCommit);
                return Result.fail(fromBalance, "Số dư không đủ (hiện có " + fromBalance + " Point)");
            }

            int toBalance = readBalance(conn, to);
            int fromAfter = fromBalance - amount;
            long toAfterLong;
            try {
                toAfterLong = Math.addExact((long) toBalance, (long) amount);
            } catch (ArithmeticException e) {
                rollbackAndRestore(conn, oldAutoCommit);
                return Result.fail(fromBalance, "Số dư Point vượt quá giới hạn");
            }
            if (toAfterLong > Integer.MAX_VALUE) {
                rollbackAndRestore(conn, oldAutoCommit);
                return Result.fail(fromBalance, "Số dư Point vượt quá giới hạn");
            }
            int toAfter = (int) toAfterLong;
            long now = System.currentTimeMillis() / 1000L;

            touchPlayer(conn, from, now);
            touchPlayer(conn, to, now);
            upsertBalance(conn, from, fromAfter, now);
            upsertBalance(conn, to, toAfter, now);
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

    private Result serialized(Supplier<Result> work) {
        try {
            return db.sync(work::get);
        } catch (Exception e) {
            LOGGER.error("[RankQuest] giao dich Point bi loi: {}", e.toString());
            return Result.fail(0, "Lỗi cơ sở dữ liệu, giao dịch đã huỷ");
        }
    }

    // ---------------- ghi (chay tren thread DB) ----------------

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

            int current = readBalance(conn, key);
            long afterLong = absolute ? value : (long) current + (long) value;
            if (afterLong < 0) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return Result.fail(current, "Số dư không đủ (hiện có " + current + " Point)");
            }
            if (afterLong > Integer.MAX_VALUE) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return Result.fail(current, "Số dư Point vượt quá giới hạn");
            }
            int after = (int) afterLong;
            if (after < 0) {
                conn.rollback();
                restoreAutoCommitAfterRollback(conn, oldAutoCommit);
                return Result.fail(current, "Số dư không đủ (hiện có " + current + " Point)");
            }

            long now = System.currentTimeMillis() / 1000L;
            int delta = after - current;
            touchPlayer(conn, key, now);
            upsertBalance(conn, key, after, now);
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
                "INSERT INTO points_balance(player_name, balance, updated_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT(player_name) DO UPDATE SET balance = excluded.balance, "
                        + "updated_at = excluded.updated_at")) {
            ps.setString(1, key);
            ps.setInt(2, balance);
            ps.setLong(3, now);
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
