package com.rankquest.auctionhouse;

import com.rankquest.db.DatabaseManager;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * Kho du lieu Auction House (bang auction_*, spec X).
 *
 * <p>Mu tin tuong: khong ghi DB moi tick; thao tac quan trong chay trong 1 transaction;
 * idempotency qua cot claim_key/transaction_id UNIQUE; khoa theo UUID.</p>
 */
public final class AhRepository {

    public enum Kind { OK, NOT_FOUND, SELF, LIMIT, BLOCKED, EXPIRED, SOLD, CANCELLED, INSUFFICIENT, BANNED, ERROR }

    /** Mot listing tren cho. */
    public record Listing(String listingId, String sellerUuid, String sellerName,
                          BigDecimal price, String itemNbt, String itemId, String itemLabel,
                          int quantity, String status, String buyerUuid, String buyerName,
                          BigDecimal fee, BigDecimal tax, BigDecimal net, String transactionId,
                          long createdAt, long expiresAt, long closedAt) {}

    /** Ket qua mot thao tac. */
    public record Op(Kind kind, String message, Listing listing, long pendingId) {
        public static Op ok(String msg, Listing l) { return new Op(Kind.OK, msg, l, 0L); }
        public static Op fail(Kind k, String msg) { return new Op(k, msg, null, 0L); }
    }

    /** Mot giao dich trong lich su. */
    public record TxRow(long rowId, String transactionId, String listingId,
                        String sellerName, String buyerName, String itemLabel, int quantity,
                        BigDecimal price, BigDecimal fee, BigDecimal tax, BigDecimal net,
                        String status, long createdAt) {}

    /** Item cho nhan trong kho. */
    public record Pending(long pendingId, String listingId, String itemNbt, String itemLabel,
                          int quantity, String reason, long createdAt) {}

    private final DatabaseManager db;

    /** DatabaseManager (dung cho cac tac vu bat dong bo tu AhManager). */
    public DatabaseManager db() {
        return db;
    }

    public AhRepository(DatabaseManager db) {
        this.db = db;
    }

    public void registerMigrations() {
        db.registerModuleMigrations(AhMigrations.MODULE_ID, AhMigrations.all());
    }

    public <T> T inTransaction(Callable<T> work) throws Exception {
        if (db.onDbThread()) return work.call();
        return db.inTransaction(work);
    }

    // ================= Đăng bán =================

    /** Tao listing + phi dang ban ghi nhan. Tra ve listing da tao. */
    public Op insertListing(String sellerUuid, String sellerName, BigDecimal price,
                            String itemNbt, String itemId, String itemLabel, int quantity,
                            int activeCount, int maxListings, long now, long expiresAt) {
        try {
            return inTransaction(() -> insertDirect(sellerUuid, sellerName, price, itemNbt,
                    itemId, itemLabel, quantity, activeCount, maxListings, now, expiresAt));
        } catch (Exception e) {
            return Op.fail(Kind.ERROR, "Không thể tạo listing");
        }
    }

    private Op insertDirect(String sellerUuid, String sellerName, BigDecimal price, String itemNbt,
                            String itemId, String itemLabel, int quantity, int activeCount,
                            int maxListings, long now, long expiresAt) throws SQLException {
        int count = countOpenBySeller(sellerUuid) + activeCount;
        if (count >= maxListings) {
            return Op.fail(Kind.LIMIT, "Bạn đã đạt giới hạn " + maxListings + " vật phẩm đăng bán");
        }
        String id = AhEngine.newListingId();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO auction_listings(listing_id,seller_uuid,seller_name,price_decimal,item_nbt,"
                        + "item_id,item_label,quantity,status,created_at,expires_at,updated_at) "
                        + "VALUES(?,?,?,?,?,?,?,?, 'open',?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, sellerUuid);
            ps.setString(3, sellerName);
            ps.setString(4, price.toPlainString());
            ps.setString(5, itemNbt);
            ps.setString(6, itemId);
            ps.setString(7, itemLabel);
            ps.setInt(8, quantity);
            ps.setLong(9, now);
            ps.setLong(10, expiresAt);
            ps.setLong(11, now);
            ps.executeUpdate();
        }
        return Op.ok("Đã đăng bán", findDirect(id));
    }

    public int countOpenBySeller(String sellerUuid) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM auction_listings WHERE seller_uuid=? AND status='open'")) {
            ps.setString(1, sellerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // ================= Mua (atomic + idempotent) =================

    /**
     * Khoa listing: status open -> pending_payment. Tra ve listing neu khoa thanh cong,
     * null neu listing khong con mo (khac phan biet qua kind khi goi tu manager).
     */
    public Op reserveForPurchase(String listingId, String buyerUuid, String buyerName, long now) {
        try {
            return inTransaction(() -> {
                Listing l = findDirect(listingId);
                if (l == null) return Op.fail(Kind.NOT_FOUND, "Không tìm thấy vật phẩm");
                if (l.sellerUuid().equals(buyerUuid) && !listingSelfAllowed()) {
                    return Op.fail(Kind.SELF, "Không thể tự mua vật phẩm của mình");
                }
                if (!"open".equals(l.status())) {
                    return Op.fail(soldOrCancelled(l.status()), stateMessage(l.status()));
                }
                if (l.expiresAt() <= now) {
                    return Op.fail(Kind.EXPIRED, "Vật phẩm đã hết hạn");
                }
                int n;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE auction_listings SET status='pending_payment',buyer_uuid=?,buyer_name=?,"
                                + "closed_at=?,updated_at=? WHERE listing_id=? AND status='open'")) {
                    ps.setString(1, buyerUuid);
                    ps.setString(2, buyerName);
                    ps.setLong(3, now);
                    ps.setLong(4, now);
                    ps.setString(5, listingId);
                    n = ps.executeUpdate();
                }
                if (n != 1) return Op.fail(Kind.SOLD, "Vật phẩm vừa được người khác mua");
                return Op.ok("Đã khóa", findDirect(listingId));
            });
        } catch (Exception e) {
            return Op.fail(Kind.ERROR, "Không thể khóa listing");
        }
    }

    private boolean listingSelfAllowed() {
        return AhState.config().allow_self_purchase;
    }

    /**
     * Sau khi tiền đã chuyển thành công: chot listing SOLD + ghi transaction + pending item cho nguoi mua.
     * Idempotent theo transactionId (UNIQUE trong auction_transactions).
     */
    public Op finalizePurchase(String listingId, String buyerUuid, String buyerName,
                               BigDecimal fee, BigDecimal tax, BigDecimal net, String transactionId,
                               long now) {
        try {
            return inTransaction(() -> {
                int existing = countTxByTransactionId(transactionId);
                if (existing > 0) {
                    return Op.ok("Đã chốt (replay)", findDirect(listingId));
                }
                int n;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE auction_listings SET status='sold',fee_decimal=?,tax_decimal=?,net_decimal=?,"
                                + "transaction_id=?,closed_at=?,updated_at=? "
                                + "WHERE listing_id=? AND status IN ('open','pending_payment')")) {
                    ps.setString(1, fee.toPlainString());
                    ps.setString(2, tax.toPlainString());
                    ps.setString(3, net.toPlainString());
                    ps.setString(4, transactionId);
                    ps.setLong(5, now);
                    ps.setLong(6, now);
                    ps.setString(7, listingId);
                    n = ps.executeUpdate();
                }
                if (n != 1) return Op.fail(Kind.SOLD, "Listing không còn ở trạng thái mua được");
                Listing l = findDirect(listingId);
                insertTx(l, buyerUuid, buyerName, transactionId, "sold", now);
                return Op.ok("Đã mua", l);
            });
        } catch (Exception e) {
            return Op.fail(Kind.ERROR, "Không thể chốt giao dịch");
        }
    }

    private void insertTx(Listing l, String buyerUuid, String buyerName, String transactionId,
                          String status, long now) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO auction_transactions(transaction_id,listing_id,seller_uuid,seller_name,"
                        + "buyer_uuid,buyer_name,item_id,item_label,quantity,price_decimal,fee_decimal,"
                        + "tax_decimal,net_decimal,status,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
            ps.setString(1, transactionId);
            ps.setString(2, l.listingId());
            ps.setString(3, l.sellerUuid());
            ps.setString(4, l.sellerName());
            ps.setString(5, buyerUuid);
            ps.setString(6, buyerName);
            ps.setString(7, l.itemId());
            ps.setString(8, l.itemLabel());
            ps.setInt(9, l.quantity());
            ps.setString(10, l.price().toPlainString());
            ps.setString(11, l.fee().toPlainString());
            ps.setString(12, l.tax().toPlainString());
            ps.setString(13, l.net().toPlainString());
            ps.setString(14, status);
            ps.setLong(15, now);
            ps.executeUpdate();
        }
    }

    private int countTxByTransactionId(String transactionId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT COUNT(*) FROM auction_transactions WHERE transaction_id=?")) {
            ps.setString(1, transactionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /** Hoan tac: listing pending_payment -> open (khi thanh toan loi / timeout). */
    public boolean reopenListing(String listingId, long now) {
        try {
            return inTransaction(() -> {
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE auction_listings SET status='open',buyer_uuid=NULL,buyer_name=NULL,"
                                + "closed_at=NULL,updated_at=? WHERE listing_id=? AND status='pending_payment'")) {
                    ps.setLong(1, now);
                    ps.setString(2, listingId);
                    return ps.executeUpdate() == 1;
                }
            });
        } catch (Exception e) {
            return false;
        }
    }

    // ================= Hủy bán =================

    public Op cancelListing(String listingId, String sellerUuid, long now) {
        try {
            return inTransaction(() -> {
                Listing l = findDirect(listingId);
                if (l == null) return Op.fail(Kind.NOT_FOUND, "Không tìm thấy listing");
                if (!l.sellerUuid().equals(sellerUuid)) {
                    return Op.fail(Kind.NOT_FOUND, "Bạn không sở hữu listing này");
                }
                if (!"open".equals(l.status())) {
                    return Op.fail(soldOrCancelled(l.status()), stateMessage(l.status()));
                }
                int n;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE auction_listings SET status='cancelled',closed_at=?,updated_at=? "
                                + "WHERE listing_id=? AND status='open'")) {
                    ps.setLong(1, now);
                    ps.setLong(2, now);
                    ps.setString(3, listingId);
                    n = ps.executeUpdate();
                }
                if (n != 1) return Op.fail(Kind.SOLD, "Listing vừa bị khóa");
                addPendingItem(l.sellerUuid(), l.sellerName(), l.listingId(), l.itemNbt(),
                        l.itemLabel(), l.quantity(), "cancelled", "cancel:" + l.listingId(), now);
                return Op.ok("Đã huỷ bán", l);
            });
        } catch (Exception e) {
            return Op.fail(Kind.ERROR, "Không thể huỷ listing");
        }
    }

    // ================= Hết hạn =================

    /** Chuyen open qua expired + dua item vao kho cho nhan cua nguoi ban. Tra ve so listing het han. */
    public int expireOverdue(long now) {
        try {
            return inTransaction(() -> {
                List<Listing> overdue = new ArrayList<>();
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT listing_id,seller_uuid,seller_name,price_decimal,item_nbt,item_id,item_label,"
                                + "quantity,status,buyer_uuid,buyer_name,fee_decimal,tax_decimal,net_decimal,"
                                + "transaction_id,created_at,expires_at,closed_at FROM auction_listings "
                                + "WHERE status='open' AND expires_at<=?")) {
                    ps.setLong(1, now);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) overdue.add(readListing(rs));
                    }
                }
                for (Listing l : overdue) {
                    try (PreparedStatement ps = db.connection().prepareStatement(
                            "UPDATE auction_listings SET status='expired',closed_at=?,updated_at=? "
                                    + "WHERE listing_id=? AND status='open'")) {
                        ps.setLong(1, now);
                        ps.setLong(2, now);
                        ps.setString(3, l.listingId());
                        ps.executeUpdate();
                    }
                    addPendingItem(l.sellerUuid(), l.sellerName(), l.listingId(), l.itemNbt(),
                            l.itemLabel(), l.quantity(), "expired", "expired:" + l.listingId(), now);
                }
                return overdue.size();
            });
        } catch (Exception e) {
            return 0;
        }
    }

    // ================= Kho chờ nhận (spec VIII) =================

    public void addPendingItem(String ownerUuid, String ownerName, String listingId, String itemNbt,
                               String itemLabel, int quantity, String reason, String claimKey, long now) {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT OR IGNORE INTO auction_pending_items(owner_uuid,owner_name,listing_id,item_nbt,"
                        + "item_label,quantity,reason,status,claim_key,created_at) "
                        + "VALUES(?,?,?,?,?,?,?, 'pending', ?, ?)")) {
            ps.setString(1, ownerUuid);
            ps.setString(2, ownerName);
            ps.setString(3, listingId);
            ps.setString(4, itemNbt);
            ps.setString(5, itemLabel);
            ps.setInt(6, quantity);
            ps.setString(7, reason);
            ps.setString(8, claimKey);
            ps.setLong(9, now);
            ps.executeUpdate();
        } catch (SQLException e) {
            // claim_key trung = da ton tai -> khong nhan 2 lan
        }
    }

    public List<Pending> pendingItems(String ownerUuid) throws SQLException {
        List<Pending> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT pending_id,listing_id,item_nbt,item_label,quantity,reason,created_at "
                        + "FROM auction_pending_items WHERE owner_uuid=? AND status='pending' ORDER BY pending_id")) {
            ps.setString(1, ownerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new Pending(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getInt(5), rs.getString(6), rs.getLong(7)));
                }
            }
        }
        return out;
    }

    /** Danh dau claiming (khoa toi khi restore/confirm) - chong nhan 2 lan. */
    public int reservePending(long pendingId, String ownerUuid) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_pending_items SET status='claiming' WHERE pending_id=? AND owner_uuid=? AND status='pending'")) {
            ps.setLong(1, pendingId);
            ps.setString(2, ownerUuid);
            return ps.executeUpdate();
        }
    }

    /** Tra lai pending neu inventory day / crash. */
    public void restorePending(long pendingId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_pending_items SET status='pending' WHERE pending_id=? AND status='claiming'")) {
            ps.setLong(1, pendingId);
            ps.executeUpdate();
        }
    }

    /** Xac nhan da trao item - chi nhan dung 1 lan. */
    public boolean confirmDelivered(long pendingId, long now) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "UPDATE auction_pending_items SET status='claimed',delivered_at=? WHERE pending_id=? AND status='claiming'")) {
            ps.setLong(1, now);
            ps.setLong(2, pendingId);
            return ps.executeUpdate() == 1;
        }
    }

    // ================= Lịch sử (spec IX) =================

    public List<TxRow> historyByBuyer(String buyerUuid, int limit) throws SQLException {
        return history("buyer_uuid", buyerUuid, limit);
    }

    public List<TxRow> historyBySeller(String sellerUuid, int limit) throws SQLException {
        return history("seller_uuid", sellerUuid, limit);
    }

    private List<TxRow> history(String column, String uuid, int limit) throws SQLException {
        List<TxRow> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT tx_row_id,transaction_id,listing_id,seller_name,buyer_name,item_label,quantity,"
                        + "price_decimal,fee_decimal,tax_decimal,net_decimal,status,created_at "
                        + "FROM auction_transactions WHERE " + column + "=? ORDER BY created_at DESC LIMIT ?")) {
            ps.setString(1, uuid);
            ps.setInt(2, Math.max(1, Math.min(200, limit)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TxRow(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7),
                            new BigDecimal(rs.getString(8)), new BigDecimal(rs.getString(9)),
                            new BigDecimal(rs.getString(10)), new BigDecimal(rs.getString(11)),
                            rs.getString(12), rs.getLong(13)));
                }
            }
        }
        return out;
    }

    // ================= Truy vấn cho / browse =================

    public enum Sort { NEWEST, PRICE_ASC, PRICE_DESC, EXPIRING, QUANTITY_DESC }

    /** Browse + search + sort + phan trang (khong tai toan bo du lieu khong can thiet). */
    public List<Listing> browse(String query, Sort sort, int offset, int limit) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT listing_id,seller_uuid,seller_name,price_decimal,item_nbt,item_id,item_label,quantity,"
                        + "status,buyer_uuid,buyer_name,fee_decimal,tax_decimal,net_decimal,transaction_id,"
                        + "created_at,expires_at,closed_at FROM auction_listings WHERE status='open'");
        List<Object> params = new ArrayList<>();
        if (query != null && !query.isBlank()) {
            String like = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(item_label) LIKE ? OR LOWER(item_id) LIKE ? OR LOWER(seller_name) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY ").append(switch (sort) {
            case PRICE_ASC -> "price_decimal+0 ASC";
            case PRICE_DESC -> "price_decimal+0 DESC";
            case EXPIRING -> "expires_at ASC";
            case QUANTITY_DESC -> "quantity DESC";
            default -> "created_at DESC";
        }).append(" LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        try (PreparedStatement ps = db.connection().prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object p = params.get(i);
                if (p instanceof Integer n) ps.setInt(i + 1, n);
                else ps.setString(i + 1, p.toString());
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<Listing> out = new ArrayList<>();
                while (rs.next()) out.add(readListing(rs));
                return out;
            }
        }
    }

    public List<Listing> listingsBySeller(String sellerUuid) throws SQLException {
        List<Listing> out = new ArrayList<>();
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT listing_id,seller_uuid,seller_name,price_decimal,item_nbt,item_id,item_label,quantity,"
                        + "status,buyer_uuid,buyer_name,fee_decimal,tax_decimal,net_decimal,transaction_id,"
                        + "created_at,expires_at,closed_at FROM auction_listings WHERE seller_uuid=? "
                        + "AND status IN ('open','pending_payment') ORDER BY created_at DESC LIMIT 45")) {
            ps.setString(1, sellerUuid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(readListing(rs));
            }
        }
        return out;
    }

    public Listing findDirect(String listingId) throws SQLException {
        if (listingId == null) return null;
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT listing_id,seller_uuid,seller_name,price_decimal,item_nbt,item_id,item_label,quantity,"
                        + "status,buyer_uuid,buyer_name,fee_decimal,tax_decimal,net_decimal,transaction_id,"
                        + "created_at,expires_at,closed_at FROM auction_listings WHERE listing_id=?")) {
            ps.setString(1, listingId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? readListing(rs) : null;
            }
        }
    }

    // ================= Ban / limit =================

    public boolean isBanned(String uuid, long now) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT banned_until FROM auction_player_limits WHERE player_uuid=?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > now;
            }
        }
    }

    public void setBan(String uuid, String name, long bannedUntil, String reason, long now) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "INSERT INTO auction_player_limits(player_uuid,player_name,banned_until,ban_reason,updated_at) "
                        + "VALUES(?,?,?,?,?) ON CONFLICT(player_uuid) DO UPDATE SET banned_until=excluded.banned_until,"
                        + "ban_reason=excluded.ban_reason,player_name=excluded.player_name,updated_at=excluded.updated_at")) {
            ps.setString(1, uuid);
            ps.setString(2, name);
            ps.setLong(3, bannedUntil);
            ps.setString(4, reason);
            ps.setLong(5, now);
            ps.executeUpdate();
        }
    }

    // ================= Admin =================

    public Op adminRemove(String listingId, long now) {
        try {
            return inTransaction(() -> {
                Listing l = findDirect(listingId);
                if (l == null) return Op.fail(Kind.NOT_FOUND, "Không tìm thấy listing");
                if ("sold".equals(l.status())) return Op.fail(Kind.SOLD, "Listing đã bán, không thể gỡ");
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "UPDATE auction_listings SET status='removed',closed_at=?,updated_at=? "
                                + "WHERE listing_id=? AND status IN ('open','pending_payment')")) {
                    ps.setLong(1, now);
                    ps.setLong(2, now);
                    ps.setString(3, listingId);
                    ps.executeUpdate();
                }
                // Gỡ xong luôn trả item cho người bán (không mất vật phẩm).
                if (!"sold".equals(l.status())) {
                    addPendingItem(l.sellerUuid(), l.sellerName(), l.listingId(), l.itemNbt(),
                            l.itemLabel(), l.quantity(), "removed", "removed:" + l.listingId(), now);
                }
                return Op.ok("Đã gỡ listing", findDirect(listingId));
            });
        } catch (Exception e) {
            return Op.fail(Kind.ERROR, "Không thể gỡ listing");
        }
    }

    // ================= Wrapper sync (goi tu server thread) =================

    public int countOpenBySellerSync(UUID sellerUuid) {
        try {
            return db.sync(() -> countOpenBySeller(sellerUuid.toString()));
        } catch (Exception e) {
            return 0;
        }
    }

    public boolean bannedSync(UUID uuid, long now) {
        try {
            return db.sync(() -> isBanned(uuid.toString(), now));
        } catch (Exception e) {
            return false;
        }
    }

    public AhRepository.Listing findSync(String listingId) {
        try {
            return db.sync(() -> findDirect(listingId));
        } catch (Exception e) {
            return null;
        }
    }

    public int expireOverdueSync(long now) {
        try {
            return db.sync(() -> expireOverdue(now));
        } catch (Exception e) {
            return 0;
        }
    }

    public java.util.Optional<Pending> pendingById(long pendingId) throws SQLException {
        try (PreparedStatement ps = db.connection().prepareStatement(
                "SELECT pending_id,listing_id,item_nbt,item_label,quantity,reason,created_at "
                        + "FROM auction_pending_items WHERE pending_id=? AND status='claiming'")) {
            ps.setLong(1, pendingId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? java.util.Optional.of(new Pending(rs.getLong(1), rs.getString(2),
                        rs.getString(3), rs.getString(4), rs.getInt(5), rs.getString(6), rs.getLong(7)))
                        : java.util.Optional.empty();
            }
        }
    }

    /** Listing bi keo dai pending_payment qua lau (sau crash) - de reconcile. */
    public List<String> findStalePendingPaymentSync(long timeoutMillis) {
        try {
            return db.sync(() -> {
                List<String> out = new ArrayList<>();
                long cutoff = System.currentTimeMillis() - timeoutMillis;
                try (PreparedStatement ps = db.connection().prepareStatement(
                        "SELECT listing_id FROM auction_listings WHERE status='pending_payment' AND updated_at<=?")) {
                    ps.setLong(1, cutoff);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) out.add(rs.getString(1));
                    }
                }
                return out;
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    // ================= helper =================

    private static Kind soldOrCancelled(String status) {
        // pending_payment = đã bị người khác khóa để thanh toán → coi như đã bán
        return "sold".equals(status) || "pending_payment".equals(status) ? Kind.SOLD : Kind.CANCELLED;
    }

    private static String stateMessage(String status) {
        return switch (status) {
            case "sold" -> "Vật phẩm đã được bán";
            case "pending_payment" -> "Vật phẩm đang được người khác thanh toán";
            case "cancelled" -> "Vật phẩm đã bị huỷ";
            case "expired" -> "Vật phẩm đã hết hạn";
            default -> "Vật phẩm không còn được bán";
        };
    }

    private Listing readListing(ResultSet rs) throws SQLException {
        return new Listing(rs.getString(1), rs.getString(2), rs.getString(3),
                new BigDecimal(rs.getString(4)), rs.getString(5), rs.getString(6), rs.getString(7),
                rs.getInt(8), rs.getString(9), rs.getString(10), rs.getString(11),
                new BigDecimal(rs.getString(12)), new BigDecimal(rs.getString(13)),
                new BigDecimal(rs.getString(14)), rs.getString(15),
                rs.getLong(16), rs.getLong(17), rs.getLong(18));
    }

}
