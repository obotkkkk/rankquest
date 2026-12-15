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

public final class AuctionRepository {
    public static final String MODULE_ID = "auction";
    public static final int REQUIRED_SCHEMA_VERSION = 1;

    public enum ResultKind { OK, NOT_FOUND, LIMIT, SELF, EXPIRED, SOLD, CANCELLED, INSUFFICIENT, ERROR }
    public record Listing(String id, String seller, BigDecimal price, String itemNbt,
                          String status, long expiresUptime, long createdAt) {}
    public record InboxItem(long id, String listingId, String itemNbt, long createdAt) {}
    public record Operation(ResultKind kind, String message, Listing listing, BigDecimal tax, BigDecimal net) {
        public static Operation ok(String message, Listing listing) { return new Operation(ResultKind.OK,message,listing,null,null); }
        public static Operation purchase(Listing listing, BigDecimal tax, BigDecimal net) { return new Operation(ResultKind.OK,"Đã mua",listing,tax,net); }
        public static Operation fail(ResultKind kind, String message) { return new Operation(kind,message,null,null,null); }
    }

    private final DatabaseManager db;
    private final AuctionEngine engine;

    public AuctionRepository(DatabaseManager db, AuctionEngine engine) {
        this.db = Objects.requireNonNull(db);
        this.engine = Objects.requireNonNull(engine);
    }

    public void registerMigrations() {
        db.registerModuleMigrations(MODULE_ID, AuctionMigrations.all());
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
                "SELECT uptime_seconds FROM auction_clock WHERE id=1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    public void persistUptime(long uptimeSeconds) throws SQLException {
        requireDbThread();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_clock SET uptime_seconds=? WHERE id=1")) {
            ps.setLong(1, Math.max(0L, uptimeSeconds));
            ps.executeUpdate();
        }
    }

    public <T> T inTransaction(Callable<T> work) throws Exception {
        Objects.requireNonNull(work);
        if (db.onDbThread() && !db.connection().getAutoCommit()) return work.call();
        return db.inTransaction(work);
    }

    public Operation createListing(String seller, BigDecimal price, String itemNbt, long wallNow) {
        try {
            return inTransaction(() -> createListingDirect(seller, price, itemNbt, wallNow));
        } catch (Exception e) {
            return Operation.fail(ResultKind.ERROR, "Không thể tạo đấu giá");
        }
    }

    private Operation createListingDirect(String seller, BigDecimal price, String itemNbt, long wallNow) throws SQLException {
        requireDbThread();
        seller = NameKey.of(seller);
        price = PointAmount.normalize(price);
        if (seller.isBlank()) return Operation.fail(ResultKind.ERROR, "Tên người chơi không hợp lệ");
        if (price.signum() <= 0) return Operation.fail(ResultKind.ERROR, "Giá phải lớn hơn 0");
        if (itemNbt == null || itemNbt.isBlank()) return Operation.fail(ResultKind.ERROR, "Không có vật phẩm");
        expireDirect(engine.nowUptime(), wallNow);
        int count = countOpenDirect(seller);
        if (count >= AuctionEngine.LISTING_LIMIT) return Operation.fail(ResultKind.LIMIT, "Bạn đã đạt giới hạn 5 vật phẩm đấu giá");
        String id = engine.newListingId();
        long uptime = engine.nowUptime();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO auction_listing(listing_id,seller_name,price_decimal,item_nbt,status,created_uptime,expires_uptime,created_at,updated_at)"
                        + " VALUES(?,?,?,?,'open',?,?,?,?)")) {
            ps.setString(1,id); ps.setString(2,seller); ps.setString(3,price.toPlainString()); ps.setString(4,itemNbt);
            ps.setLong(5,uptime); ps.setLong(6,uptime + AuctionEngine.EXPIRY_SECONDS);
            ps.setLong(7,wallNow); ps.setLong(8,wallNow);
            ps.executeUpdate();
        }
        return Operation.ok("Đã đăng đấu giá §f" + id, findListingDirect(id));
    }

    public Operation purchase(String listingId, String buyer, String purchaseIdempotency, long wallNow) {
        try { return inTransaction(() -> purchaseDirect(listingId, buyer, purchaseIdempotency, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Giao dịch đấu giá lỗi"); }
    }

    private Operation purchaseDirect(String listingId, String buyer, String purchaseIdempotency, long wallNow) throws SQLException {
        requireDbThread();
        buyer = NameKey.of(buyer);
        if (buyer.isEmpty()) return Operation.fail(ResultKind.ERROR, "Người mua không hợp lệ");
        try (PreparedStatement ps=db.connection().prepareStatement(
                "SELECT listing_id,price_decimal,tax_decimal,net_decimal FROM auction_claim WHERE claim_key=?")) {
            ps.setString(1,purchaseIdempotency);
            try(ResultSet rs=ps.executeQuery()) {
                if(rs.next()) {
                    Listing replay=findListingDirect(rs.getString(1));
                    return Operation.purchase(replay,
                            new BigDecimal(rs.getString(3)),new BigDecimal(rs.getString(4)));
                }
            }
        }
        expireDirect(engine.nowUptime(), wallNow);
        Listing listing = findListingDirect(listingId);
        if (listing == null) return Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy vật phẩm");
        if (listing.seller().equalsIgnoreCase(buyer)) return Operation.fail(ResultKind.SELF, "Không thể tự mua vật phẩm của mình");
        if (!"open".equalsIgnoreCase(listing.status())) {
            return "sold".equalsIgnoreCase(listing.status())
                    ? Operation.fail(ResultKind.SOLD, "Vật phẩm đã được bán")
                    : Operation.fail(ResultKind.CANCELLED, "Vật phẩm không còn được bán");
        }
        if (engine.expired(listing.expiresUptime())) return Operation.fail(ResultKind.EXPIRED, "Vật phẩm đã hết hạn");
        BigDecimal price = listing.price();
        BigDecimal buyerBalance = readDecimalBalance(buyer);
        if (buyerBalance.compareTo(price) < 0) return Operation.fail(ResultKind.INSUFFICIENT, "Không đủ Point");
        int update;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_listing SET status='sold',buyer_name=?,purchase_key=?,sold_at=?,updated_at=? "
                        + "WHERE listing_id=? AND status='open'")) {
            ps.setString(1,buyer); ps.setString(2,purchaseIdempotency); ps.setLong(3,wallNow); ps.setLong(4,wallNow); ps.setString(5,listingId);
            update = ps.executeUpdate();
        }
        if (update != 1) return Operation.fail(ResultKind.SOLD, "Vật phẩm vừa được bán hoặc đang khóa");

        BigDecimal tax = engine.tax(price);
        BigDecimal net = engine.net(price);
        setDecimalBalance(buyer, buyerBalance.subtract(price), price.negate(), "auction-purchase", purchaseIdempotency, buyer);
        setDecimalBalance(listing.seller(), readDecimalBalance(listing.seller()).add(net), net, "auction-sale", purchaseIdempotency + ":seller", listing.seller());
        adjustServerBank(tax, "auction-tax", purchaseIdempotency + ":tax", buyer);
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO auction_inbox(owner_name,listing_id,item_nbt,status,claim_key,created_at)"
                        + " VALUES(?,?,?,'pending',?,?)")) {
            ps.setString(1, buyer); ps.setString(2, listingId); ps.setString(3, listing.itemNbt());
            ps.setString(4, purchaseIdempotency + ":inbox"); ps.setLong(5, wallNow); ps.executeUpdate();
        }
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO auction_claim(claim_key,listing_id,buyer_name,seller_name,price_decimal,tax_decimal,net_decimal,result,created_at)"
                        + " VALUES(?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1,purchaseIdempotency); ps.setString(2,listingId); ps.setString(3,buyer); ps.setString(4,listing.seller());
            ps.setString(5,price.toPlainString()); ps.setString(6,tax.toPlainString()); ps.setString(7,net.toPlainString());
            ps.setString(8,"sold"); ps.setLong(9,wallNow); ps.executeUpdate();
        }
        return Operation.purchase(findListingDirect(listingId), tax, net);
    }

    public Operation cancel(String listingId, String seller, long wallNow) {
        try { return inTransaction(() -> cancelDirect(listingId, seller, wallNow)); }
        catch (Exception e) { return Operation.fail(ResultKind.ERROR, "Không thể huỷ"); }
    }

    private Operation cancelDirect(String listingId, String seller, long wallNow) throws SQLException {
        requireDbThread();
        seller = NameKey.of(seller);
        Listing listing = findListingDirect(listingId);
        if (listing == null) return Operation.fail(ResultKind.NOT_FOUND, "Không tìm thấy");
        if (!listing.seller().equalsIgnoreCase(seller)) return Operation.fail(ResultKind.ERROR, "Bạn không sở hữu vật phẩm");
        if ("sold".equalsIgnoreCase(listing.status())) return Operation.fail(ResultKind.SOLD, "Vật phẩm đã bán, không thể huỷ");
        if (!"open".equalsIgnoreCase(listing.status())) return Operation.fail(ResultKind.CANCELLED, "Vật phẩm không còn mở");
        int n;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_listing SET status='cancelled',updated_at=? WHERE listing_id=? AND status='open'")) {
            ps.setLong(1,wallNow); ps.setString(2,listingId); n=ps.executeUpdate();
        }
        if (n != 1) return Operation.fail(ResultKind.SOLD, "Không thể huỷ: vật phẩm đã được khóa");
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO auction_inbox(owner_name,listing_id,item_nbt,status,claim_key,created_at)"
                        + " VALUES(?,?,?,'pending',?,?)")) {
            ps.setString(1,seller); ps.setString(2,listingId); ps.setString(3,listing.itemNbt());
            ps.setString(4,"cancel:" + listingId); ps.setLong(5,wallNow); ps.executeUpdate();
        }
        return Operation.ok("Đã huỷ đấu giá", listing);
    }

    public List<Listing> listOpen(long wallNow) throws SQLException {
        requireDbThread();
        expireDirect(engine.nowUptime(), wallNow);
        List<Listing> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT listing_id,seller_name,price_decimal,item_nbt,status,expires_uptime,created_at "
                        + "FROM auction_listing WHERE status='open' ORDER BY created_at DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) out.add(readListing(rs));
        }
        return out;
    }

    public List<Listing> listBySeller(String seller) throws SQLException {
        requireDbThread();
        List<Listing> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT listing_id,seller_name,price_decimal,item_nbt,status,expires_uptime,created_at "
                        + "FROM auction_listing WHERE seller_name=? ORDER BY created_at DESC")) {
            ps.setString(1,NameKey.of(seller));
            try (ResultSet rs=ps.executeQuery()) { while(rs.next()) out.add(readListing(rs)); }
        }
        return out;
    }

    public Listing findForTest(String listingId) throws SQLException {
        requireDbThread();
        return findListingDirect(listingId);
    }

    public List<InboxItem> pendingInbox(String owner) throws SQLException {
        requireDbThread();
        List<InboxItem> out = new ArrayList<>();
        try (PreparedStatement ps=db.connection().prepareStatement(
                "SELECT inbox_id,listing_id,item_nbt,created_at FROM auction_inbox WHERE owner_name=? AND status='pending' ORDER BY inbox_id")) {
            ps.setString(1,NameKey.of(owner));
            try(ResultSet rs=ps.executeQuery()) { while(rs.next()) out.add(new InboxItem(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4))); }
        }
        return out;
    }

    public int claimAll(String owner, long wallNow) throws SQLException {
        requireDbThread();
        int[] count={0};
        try {
            inTransaction(() -> {
                try (PreparedStatement ps=db.connection().prepareStatement(
                        "UPDATE auction_inbox SET status='claimed',claimed_at=? WHERE owner_name=? AND status='pending'")) {
                    ps.setLong(1,wallNow); ps.setString(2,NameKey.of(owner)); count[0]=ps.executeUpdate();
                }
                return count[0];
            });
        } catch(Exception e) {
            throw new SQLException("claim failed",e);
        }
        return count[0];
    }

    public int claimListing(String owner, String listingId, long wallNow) throws SQLException {
        requireDbThread();
        try (PreparedStatement ps=db.connection().prepareStatement(
                "UPDATE auction_inbox SET status='claimed',claimed_at=? "
                        + "WHERE owner_name=? AND listing_id=? AND status IN ('pending','claiming')")) {
            ps.setLong(1,wallNow); ps.setString(2,NameKey.of(owner)); ps.setString(3,listingId);
            return ps.executeUpdate();
        }
    }

    public int claimListingSync(String owner, String listingId, long wallNow) {
        try { return db.sync(() -> claimListing(owner, listingId, wallNow)); }
        catch(Exception e) { return 0; }
    }

    public int reserveInbox(String owner) throws SQLException {
        requireDbThread();
        try (PreparedStatement ps=db.connection().prepareStatement(
                "UPDATE auction_inbox SET status='claiming' "
                        + "WHERE owner_name=? AND status='pending'")) {
            ps.setString(1, NameKey.of(owner));
            return ps.executeUpdate();
        }
    }

    public int restoreClaiming(String owner) throws SQLException {
        requireDbThread();
        try (PreparedStatement ps=db.connection().prepareStatement(
                "UPDATE auction_inbox SET status='pending' "
                        + "WHERE owner_name=? AND status='claiming'")) {
            ps.setString(1, NameKey.of(owner));
            return ps.executeUpdate();
        }
    }

    public void expireDirect(long uptime, long wallNow) throws SQLException {
        try (PreparedStatement ps=db.connection().prepareStatement(
                "UPDATE auction_listing SET status='expired',updated_at=? WHERE status='open' AND expires_uptime<=?")) {
            ps.setLong(1,wallNow); ps.setLong(2,uptime); ps.executeUpdate();
        }
        // Expired listings enter seller inbox too.
        try (PreparedStatement ps=db.connection().prepareStatement(
                "INSERT OR IGNORE INTO auction_inbox(owner_name,listing_id,item_nbt,status,claim_key,created_at) "
                        + "SELECT seller_name,listing_id,item_nbt,'pending','expired:'||listing_id,? "
                        + "FROM auction_listing WHERE status='expired'")) {
            ps.setLong(1,wallNow); ps.executeUpdate();
        }
    }

    private int countOpenDirect(String seller) throws SQLException {
        try (PreparedStatement ps=db.connection().prepareStatement(
                "SELECT COUNT(*) FROM auction_listing WHERE seller_name=? AND status='open'")) {
            ps.setString(1,seller);
            try(ResultSet rs=ps.executeQuery()) { return rs.next()?rs.getInt(1):0; }
        }
    }

    private Listing findListingDirect(String id) throws SQLException {
        if (id==null) return null;
        try (PreparedStatement ps=db.connection().prepareStatement(
                "SELECT listing_id,seller_name,price_decimal,item_nbt,status,expires_uptime,created_at "
                        + "FROM auction_listing WHERE listing_id=?")) {
            ps.setString(1,id);
            try(ResultSet rs=ps.executeQuery()) { return rs.next()?readListing(rs):null; }
        }
    }

    private Listing readListing(ResultSet rs) throws SQLException {
        return new Listing(rs.getString(1),rs.getString(2),new BigDecimal(rs.getString(3)),
                rs.getString(4),rs.getString(5),rs.getLong(6),rs.getLong(7));
    }

    private BigDecimal readDecimalBalance(String player) throws SQLException {
        try (PreparedStatement ps=db.connection().prepareStatement(
                "SELECT balance_decimal FROM points_balance WHERE player_name=?")) {
            ps.setString(1,NameKey.of(player));
            try(ResultSet rs=ps.executeQuery()) { return rs.next() ? new BigDecimal(rs.getString(1)) : BigDecimal.ZERO; }
        }
    }

    private void setDecimalBalance(String player, BigDecimal balance, BigDecimal delta,
                                   String reason, String idem, String actor) throws SQLException {
        player=NameKey.of(player);
        long now=System.currentTimeMillis()/1000L;
        try (PreparedStatement ps=db.connection().prepareStatement(
                "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) VALUES(?,?,?,?) "
                        + "ON CONFLICT(player_name) DO UPDATE SET balance=excluded.balance,balance_decimal=excluded.balance_decimal,updated_at=excluded.updated_at")) {
            ps.setString(1,player); ps.setInt(2,balance.setScale(0,java.math.RoundingMode.DOWN).intValueExact());
            ps.setString(3,balance.toPlainString()); ps.setLong(4,now); ps.executeUpdate();
        }
        try (PreparedStatement ps=db.connection().prepareStatement(
                "INSERT INTO transactions(player_name,amount,balance_after,reason,idempotency_key,created_at,amount_decimal,balance_after_decimal)"
                        + " VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1,player); ps.setInt(2,delta.setScale(0,java.math.RoundingMode.DOWN).intValueExact());
            ps.setInt(3,balance.setScale(0,java.math.RoundingMode.DOWN).intValueExact());
            ps.setString(4,reason); ps.setString(5,idem); ps.setLong(6,now); ps.setString(7,delta.toPlainString()); ps.setString(8,balance.toPlainString()); ps.executeUpdate();
        }
    }

    private void adjustServerBank(BigDecimal amount, String reason, String idem, String actor) throws SQLException {
        BigDecimal before;
        try (PreparedStatement ps=db.connection().prepareStatement("SELECT balance_decimal FROM server_bank WHERE id=1");
             ResultSet rs=ps.executeQuery()) {
            before=rs.next()?new BigDecimal(rs.getString(1)):BigDecimal.ZERO;
        }
        BigDecimal after=before.add(amount);
        try (PreparedStatement ps=db.connection().prepareStatement(
                "UPDATE server_bank SET balance_decimal=?,balance=?,updated_at=? WHERE id=1")) {
            ps.setString(1,after.toPlainString()); ps.setInt(2,after.setScale(0,java.math.RoundingMode.DOWN).intValueExact());
            ps.setLong(3,System.currentTimeMillis()); ps.executeUpdate();
        }
        try (PreparedStatement ps=db.connection().prepareStatement(
                "INSERT OR IGNORE INTO server_bank_transaction(idempotency_key,delta_decimal,balance_before_decimal,balance_after_decimal,reason,reference,actor,created_at)"
                        + " VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setString(1,idem); ps.setString(2,amount.toPlainString()); ps.setString(3,before.toPlainString());
            ps.setString(4,after.toPlainString()); ps.setString(5,reason); ps.setString(6,idem);
            ps.setString(7,actor); ps.setLong(8,System.currentTimeMillis()); ps.executeUpdate();
        }
    }

    private void requireDbThread() {
        if (!db.onDbThread()) throw new IllegalStateException("Auction DB operation must run on DB thread");
    }
}
