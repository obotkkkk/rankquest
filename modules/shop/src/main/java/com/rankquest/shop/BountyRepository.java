package com.rankquest.shop;

import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;

public final class BountyRepository {
    public static final String MODULE_ID = "kill-bounty";
    public static final int REQUIRED_SCHEMA_VERSION = 1;

    public enum ResultKind { OK, NOT_FOUND, SELF, TARGET, LIMIT, EXPIRED, COMPLETED, CANCELLED, INSUFFICIENT, INVALID, ERROR }

    public record Bounty(String id, String creator, String target, BigDecimal reward,
                         String status, long expiresUptime, long createdAt,
                         String acceptedBy, String killer) {}
    public record Acceptance(String bountyId, String player, String status, long acceptedAt) {}
    public record Operation(ResultKind kind, String message, Bounty bounty, BigDecimal tax, BigDecimal net) {
        public static Operation ok(String message, Bounty bounty) { return new Operation(ResultKind.OK, message, bounty, null, null); }
        public static Operation completed(Bounty bounty, BigDecimal tax, BigDecimal net) {
            return new Operation(ResultKind.OK, "Kill Bounty hoàn thành", bounty, tax, net);
        }
        public static Operation fail(ResultKind kind, String message) { return new Operation(kind, message, null, null, null); }
    }

    private final DatabaseManager db;
    private final BountyEngine engine;

    public BountyRepository(DatabaseManager db, BountyEngine engine) {
        this.db = Objects.requireNonNull(db);
        this.engine = Objects.requireNonNull(engine);
    }

    public void registerMigrations() {
        db.registerModuleMigrations(MODULE_ID, BountyMigrations.all());
    }

    public boolean schemaReady() {
        try { return db.sync(this::moduleSchemaVersion) >= REQUIRED_SCHEMA_VERSION; }
        catch (Exception e) { return false; }
    }

    public int moduleSchemaVersion() throws SQLException {
        requireDbThread();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT version FROM module_schema WHERE module_id=?")) {
            ps.setString(1, MODULE_ID);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        }
    }

    public int uptimeSeconds() throws SQLException {
        requireDbThread();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT uptime_seconds FROM kill_bounty_clock WHERE id=1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public void persistUptime(long uptimeSeconds) throws SQLException {
        requireDbThread();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounty_clock SET uptime_seconds=? WHERE id=1")) {
            ps.setLong(1, Math.max(0L, uptimeSeconds));
            ps.executeUpdate();
        }
    }

    public <T> T inTransaction(Callable<T> work) throws Exception {
        Objects.requireNonNull(work);
        if (db.onDbThread() && !db.connection().getAutoCommit()) return work.call();
        return db.inTransaction(work);
    }

    public Operation create(String creator, String target, BigDecimal reward, long wallNow) {
        try { return inTransaction(() -> createDirect(creator, target, reward, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Không thể tạo Kill Bounty"); }
    }

    private Operation createDirect(String creator, String target, BigDecimal reward, long wallNow) throws SQLException {
        requireDbThread();
        creator = NameKey.of(creator);
        target = NameKey.of(target);
        reward = PointAmount.normalize(reward);
        if (!engine.valid(creator, target)) return Operation.fail(ResultKind.SELF, "Không thể treo thưởng trên chính mình");
        expireDirect(engine.nowUptime(), wallNow);
        if (reward.signum() <= 0) return Operation.fail(ResultKind.INVALID, "Point thưởng phải lớn hơn 0");
        BigDecimal balance = readDecimalBalance(creator);
        if (balance.compareTo(reward) < 0) return Operation.fail(ResultKind.INSUFFICIENT, "Không đủ Point để ký quỹ");
        setDecimalBalance(creator, balance.subtract(reward),
                reward.negate(), "kill-bounty-escrow", "bounty:create:" + creator + ":" + wallNow, creator);
        String id = engine.newBountyId();
        long uptime = engine.nowUptime();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO kill_bounties(bounty_id,creator_name,target_name,reward_decimal,status,"
                        + "created_uptime,expires_uptime,created_at,updated_at)"
                        + " VALUES(?,?,?,?, 'open',?,?,?,?)")) {
            ps.setString(1, id); ps.setString(2, creator); ps.setString(3, target);
            ps.setString(4, reward.toPlainString()); ps.setLong(5, uptime);
            ps.setLong(6, uptime + BountyEngine.EXPIRY_SECONDS); ps.setLong(7, wallNow); ps.setLong(8, wallNow);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO kill_bounty_escrow(bounty_id,amount_decimal,status,held_at)"
                        + " VALUES(?,?,'held',?)")) {
            ps.setString(1, id);
            ps.setString(2, reward.toPlainString());
            ps.setLong(3, wallNow);
            ps.executeUpdate();
        }
        return Operation.ok("Đã treo Kill Bounty §f" + id, findBountyDirect(id));
    }

    public Operation accept(String bountyId, String player, long wallNow) {
        try { return inTransaction(() -> acceptDirect(bountyId, player, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Không thể nhận nhiệm vụ Kill Bounty"); }
    }

    private Operation acceptDirect(String bountyId, String player, long wallNow) throws SQLException {
        requireDbThread();
        player = NameKey.of(player);
        expireDirect(engine.nowUptime(), wallNow);
        Bounty b = findBountyDirect(bountyId);
        if (b == null) return Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy Kill Bounty");
        if ("completed".equalsIgnoreCase(b.status())) return Operation.fail(ResultKind.COMPLETED, "Bounty đã được hoàn thành");
        if ("cancelled".equalsIgnoreCase(b.status())) return Operation.fail(ResultKind.CANCELLED, "Bounty đã bị huỷ");
        if ("expired".equalsIgnoreCase(b.status())) return Operation.fail(ResultKind.EXPIRED, "Bounty đã hết hạn");
        if (b.creator().equalsIgnoreCase(player)) return Operation.fail(ResultKind.SELF, "Người treo thưởng không thể nhận nhiệm vụ");
        if (b.target().equalsIgnoreCase(player)) return Operation.fail(ResultKind.TARGET, "Mục tiêu không thể nhận nhiệm vụ");
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO kill_bounty_acceptances(bounty_id,player_name,status,accepted_at)"
                        + " VALUES(?,?,'active',?)")) {
            ps.setString(1, b.id()); ps.setString(2, player); ps.setLong(3, wallNow); ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounties SET accepted_by=COALESCE(accepted_by,?), status='accepted', updated_at=? "
                        + "WHERE bounty_id=? AND status='open'")) {
            ps.setString(1, player); ps.setLong(2, wallNow); ps.setString(3, b.id()); ps.executeUpdate();
        }
        return Operation.ok("Đã nhận nhiệm vụ săn §f" + b.target(), findBountyDirect(b.id()));
    }

    public Operation complete(String bountyId, String target, String killer, String claimKey, long wallNow) {
        try { return inTransaction(() -> completeDirect(bountyId, target, killer, claimKey, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Không thể hoàn thành Kill Bounty"); }
    }

    /** Được gọi bởi combat event: chỉ bounty khớp mục tiêu mới được xét. */
    public List<Operation> completeByKill(String killer, String target, long wallNow) {
        try {
            return inTransaction(() -> {
                expireDirect(engine.nowUptime(), wallNow);
                List<Operation> out = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT bounty_id FROM kill_bounties "
                                + "WHERE target_name=? AND status IN ('open','accepted')")) {
                    ps.setString(1, NameKey.of(target));
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String id = rs.getString(1);
                            out.add(completeDirect(id, target, killer,
                                    "bounty:kill:" + id + ":" + NameKey.of(killer), wallNow));
                        }
                    }
                }
                return out;
            });
        } catch (Exception e) {
            return List.of(Operation.fail(ResultKind.ERROR, "Không thể xử lý Kill Bounty"));
        }
    }

    private Operation completeDirect(String bountyId, String target, String killer, String claimKey, long wallNow) throws SQLException {
        requireDbThread();
        target = NameKey.of(target);
        killer = NameKey.of(killer);
        expireDirect(engine.nowUptime(), wallNow);
        if (claimKey != null && !claimKey.isBlank()) {
            try (PreparedStatement ps = db.connection().prepareStatement(
                    "SELECT bounty_id,reward_decimal,tax_decimal,net_decimal FROM kill_bounty_claim WHERE claim_key=?")) {
                ps.setString(1, claimKey);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        Bounty replay = findBountyDirect(rs.getString(1));
                        return replay == null ? Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy bounty")
                                : Operation.completed(replay, new BigDecimal(rs.getString(3)), new BigDecimal(rs.getString(4)));
                    }
                }
            }
        }
        Bounty b = findBountyDirect(bountyId);
        if (b == null) return Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy Kill Bounty");
        if (!"open".equalsIgnoreCase(b.status()) && !"accepted".equalsIgnoreCase(b.status())) {
            if ("completed".equalsIgnoreCase(b.status())) return Operation.fail(ResultKind.COMPLETED, "Kill Bounty đã được hoàn thành");
            if ("cancelled".equalsIgnoreCase(b.status())) return Operation.fail(ResultKind.CANCELLED, "Kill Bounty đã bị huỷ");
            return Operation.fail(ResultKind.EXPIRED, "Kill Bounty đã hết hạn");
        }
        if (!b.target().equalsIgnoreCase(target)) return Operation.fail(ResultKind.TARGET, "Kill không khớp mục tiêu bounty");
        if (b.creator().equalsIgnoreCase(killer)) return Operation.fail(ResultKind.SELF, "Người treo thưởng không thể nhận thưởng");
        if (engine.expired(b.expiresUptime())) return Operation.fail(ResultKind.EXPIRED, "Kill Bounty đã hết hạn");
        if (hasAcceptanceDirect(b.id()) && !hasAcceptanceForDirect(b.id(), killer))
            return Operation.fail(ResultKind.INVALID, "Bạn chưa nhận nhiệm vụ này");
        int updated;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounties SET status='completed',killer_name=?,completed_at=?,updated_at=? "
                        + "WHERE bounty_id=? AND status IN ('open','accepted')")) {
            ps.setString(1, killer); ps.setLong(2, wallNow); ps.setLong(3, wallNow); ps.setString(4, b.id());
            updated = ps.executeUpdate();
        }
        if (updated != 1) return Operation.fail(ResultKind.COMPLETED, "Kill Bounty đã có người nhận thưởng");

        BigDecimal tax = engine.tax(b.reward());
        BigDecimal net = engine.net(b.reward());
        setDecimalBalance(killer, readDecimalBalance(killer).add(net),
                net, "kill-bounty-reward", "bounty:complete:" + b.id(), killer);
        adjustServerBank(tax, "kill-bounty-tax", "bounty:tax:" + b.id(), killer);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounty_escrow SET status='released',released_at=? WHERE bounty_id=?")) {
            ps.setLong(1, wallNow); ps.setString(2, b.id()); ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO kill_bounty_claim(claim_key,bounty_id,killer_name,creator_name,target_name,"
                        + "reward_decimal,tax_decimal,net_decimal,result,created_at)"
                        + " VALUES(?,?,?,?,?,?,?,?, 'completed',?)")) {
            ps.setString(1, claimKey == null || claimKey.isBlank() ? "bounty:claim:" + b.id() : claimKey);
            ps.setString(2, b.id()); ps.setString(3, killer); ps.setString(4, b.creator());
            ps.setString(5, b.target()); ps.setString(6, b.reward().toPlainString());
            ps.setString(7, tax.toPlainString()); ps.setString(8, net.toPlainString()); ps.setLong(9, wallNow);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounty_acceptances SET status='completed',completed_at=? "
                        + "WHERE bounty_id=? AND player_name=?")) {
            ps.setLong(1, wallNow); ps.setString(2, b.id()); ps.setString(3, killer); ps.executeUpdate();
        }
        return Operation.completed(findBountyDirect(b.id()), tax, net);
    }

    public Operation cancel(String bountyId, String creator, long wallNow) {
        try { return inTransaction(() -> cancelDirect(bountyId, creator, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Không thể huỷ Kill Bounty"); }
    }

    private Operation cancelDirect(String bountyId, String creator, long wallNow) throws SQLException {
        requireDbThread();
        creator = NameKey.of(creator);
        expireDirect(engine.nowUptime(), wallNow);
        Bounty b = findBountyDirect(bountyId);
        if (b == null) return Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy Kill Bounty");
        if (!b.creator().equalsIgnoreCase(creator)) return Operation.fail(ResultKind.SELF, "Chỉ người treo thưởng mới được huỷ");
        if (!"open".equalsIgnoreCase(b.status()) && !"accepted".equalsIgnoreCase(b.status()))
            return Operation.fail(ResultKind.CANCELLED, "Kill Bounty không còn khả dụng để huỷ");
        int updated;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounties SET status='cancelled',cancelled_at=?,updated_at=? "
                        + "WHERE bounty_id=? AND status IN ('open','accepted')")) {
            ps.setLong(1, wallNow); ps.setLong(2, wallNow); ps.setString(3, b.id()); updated = ps.executeUpdate();
        }
        if (updated != 1) return Operation.fail(ResultKind.CANCELLED, "Kill Bounty không còn khả dụng");
        setDecimalBalance(creator, readDecimalBalance(creator).add(b.reward()),
                b.reward(), "kill-bounty-refund", "bounty:cancel:" + b.id(), creator);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounty_escrow SET status='refunded',released_at=? WHERE bounty_id=?")) {
            ps.setLong(1, wallNow); ps.setString(2, b.id()); ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE kill_bounty_acceptances SET status='cancelled' WHERE bounty_id=? AND status='active'")) {
            ps.setString(1, b.id()); ps.executeUpdate();
        }
        return Operation.ok("Đã huỷ bounty và hoàn lại đủ §e" + PointAmount.format(b.reward()) + " Point", findBountyDirect(b.id()));
    }

    public void expireDirect(long uptime, long wallNow) throws SQLException {
        requireDbThread();
        persistUptime(uptime);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT bounty_id FROM kill_bounties WHERE status IN ('open','accepted') AND expires_uptime<=?")) {
            ps.setLong(1, uptime);
            List<String> ids = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) ids.add(rs.getString(1)); }
            for (String id : ids) {
                Bounty b = findBountyDirect(id);
                if (b == null) continue;
                try (PreparedStatement up = db.connection().prepareStatement(
                        "UPDATE kill_bounties SET status='expired',cancelled_at=?,updated_at=? "
                                + "WHERE bounty_id=? AND status IN ('open','accepted')")) {
                    up.setLong(1, wallNow); up.setLong(2, wallNow); up.setString(3, id); up.executeUpdate();
                }
                setDecimalBalance(b.creator(), readDecimalBalance(b.creator()).add(b.reward()),
                        b.reward(), "kill-bounty-expiry-refund",
                        "bounty:expire:" + b.id(), b.creator());
                try (PreparedStatement es = db.connection().prepareStatement(
                        "UPDATE kill_bounty_escrow SET status='refunded',released_at=? WHERE bounty_id=?")) {
                    es.setLong(1, wallNow); es.setString(2, b.id()); es.executeUpdate();
                }
                try (PreparedStatement ac = db.connection().prepareStatement(
                        "UPDATE kill_bounty_acceptances SET status='expired' WHERE bounty_id=? AND status='active'")) {
                    ac.setString(1, b.id()); ac.executeUpdate();
                }
            }
        }
    }

    public List<Bounty> listOpen() throws SQLException {
        requireDbThread();
        expireDirect(engine.nowUptime(), System.currentTimeMillis());
        List<Bounty> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT bounty_id,creator_name,target_name,reward_decimal,status,expires_uptime,"
                        + "created_at,accepted_by,killer_name FROM kill_bounties "
                        + "WHERE status IN ('open','accepted') ORDER BY expires_uptime, created_at DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) out.add(row(rs));
        }
        return out;
    }

    public List<Bounty> listOpenForTest() throws SQLException { return listOpen(); }

    public Bounty findForTest(String id) throws SQLException { return findBountyDirect(id); }

    private Bounty findBountyDirect(String id) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT bounty_id,creator_name,target_name,reward_decimal,status,expires_uptime,"
                        + "created_at,accepted_by,killer_name FROM kill_bounties WHERE bounty_id=?")) {
            ps.setString(1, id);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? row(rs) : null; }
        }
    }

    private Bounty row(ResultSet rs) throws SQLException {
        return new Bounty(rs.getString(1), rs.getString(2), rs.getString(3),
                new BigDecimal(rs.getString(4)), rs.getString(5), rs.getLong(6),
                rs.getLong(7), rs.getString(8), rs.getString(9));
    }

    private boolean hasAcceptanceDirect(String bountyId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM kill_bounty_acceptances WHERE bounty_id=?")) {
            ps.setString(1, bountyId);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    private boolean hasAcceptanceForDirect(String bountyId, String player) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT 1 FROM kill_bounty_acceptances WHERE bounty_id=? AND player_name=?")) {
            ps.setString(1, bountyId); ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    private BigDecimal readDecimalBalance(String player) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT balance_decimal FROM points_balance WHERE player_name=?")) {
            ps.setString(1, NameKey.of(player));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new BigDecimal(rs.getString(1));
            }
        }
        return BigDecimal.ZERO;
    }

    private void setDecimalBalance(String player, BigDecimal balance, BigDecimal delta,
                                   String reason, String idem, String actor) throws SQLException {
        String key = NameKey.of(player);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) "
                        + "VALUES(?,0,?,?) ON CONFLICT(player_name) DO UPDATE SET "
                        + "balance=excluded.balance,balance_decimal=excluded.balance_decimal,updated_at=excluded.updated_at")) {
            ps.setString(1, key); ps.setInt(2, balance.setScale(0, java.math.RoundingMode.DOWN).intValue());
            ps.setString(3, balance.toPlainString()); ps.setLong(4, System.currentTimeMillis()); ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO economy_history(player_name,delta,balance_after,reason,actor,created_at,"
                            + "delta_decimal,balance_after_decimal) VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, key); ps.setInt(2, delta.setScale(0, java.math.RoundingMode.DOWN).intValue());
                ps.setInt(3, balance.setScale(0, java.math.RoundingMode.DOWN).intValue());
                ps.setString(4, reason); ps.setString(5, actor); ps.setLong(6, System.currentTimeMillis());
                ps.setString(7, delta.toPlainString()); ps.setString(8, balance.toPlainString());
            ps.executeUpdate();
        }
    }

    private void adjustServerBank(BigDecimal delta, String reason, String idem, String actor) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT balance_decimal FROM server_bank WHERE id=1")) {
            try (ResultSet rs = ps.executeQuery()) {
                BigDecimal before = rs.next() ? new BigDecimal(rs.getString(1)) : BigDecimal.ZERO;
                BigDecimal after = before.add(delta);
                if (after.signum() < 0) throw new SQLException("Server bank insufficient");
                try (PreparedStatement up = db.connection().prepareStatement(
                        "UPDATE server_bank SET balance_decimal=?,balance=?,updated_at=? WHERE id=1")) {
                    up.setString(1, after.toPlainString()); up.setLong(2, after.setScale(0, java.math.RoundingMode.DOWN).longValue());
                    up.setLong(3, System.currentTimeMillis()); up.executeUpdate();
                }
                try (PreparedStatement tx = db.connection().prepareStatement(
                        "INSERT OR IGNORE INTO server_bank_transaction(idempotency_key,delta_decimal,"
                                + "balance_before_decimal,balance_after_decimal,reason,reference,actor,created_at)"
                                + " VALUES(?,?,?,?,?,?,?,?)")) {
                    tx.setString(1, idem); tx.setString(2, delta.toPlainString()); tx.setString(3, before.toPlainString());
                    tx.setString(4, after.toPlainString()); tx.setString(5, reason); tx.setString(6, idem);
                    tx.setString(7, actor); tx.setLong(8, System.currentTimeMillis()); tx.executeUpdate();
                }
            }
        }
    }

    private void requireDbThread() {
        if (!db.onDbThread()) throw new IllegalStateException("Kill Bounty DB operation must run on rankquest-db");
    }
}
