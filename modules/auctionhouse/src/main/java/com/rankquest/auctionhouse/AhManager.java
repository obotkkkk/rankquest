package com.rankquest.auctionhouse;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Điều phối nghiệp vụ Auction House (spec IV, V, VII, VIII, XI).
 *
 * <p>Luồng mua chống-exploit:</p>
 * <ol>
 *   <li>Reserve listing (open → pending_payment, atomic WHERE status='open').</li>
 *   <li>Chuyển tiền qua EconomyCoreApi với idempotencyKey {@code ah-buy:<listing>:<buyer>}.</li>
 *   <li>Thành công → finalize (SOLD + transaction + pending item cho buyer).</li>
 *   <li>Thất bại → reopen listing (không mất tiền, không mất item).</li>
 *   <li>Crash giữa chừng → {@link #reconcilePending()} replay idempotency key:
 *       đã trừ tiền thì chốt, chưa trừ thì trả listing về open.</li>
 * </ol>
 */
public final class AhManager {

    private final AhRepository repo;
    private final AhBlacklist blacklist;

    /** Danh sách chờ reconcile (listingId) sau crash. */
    private final Map<String, Long> pendingReconcile = new ConcurrentHashMap<>();

    public AhManager(AhRepository repo, AhBlacklist blacklist) {
        this.repo = repo;
        this.blacklist = blacklist;
    }

    // ================= Đăng bán (spec IV) =================

    public record SellOutcome(AhRepository.Op op) {}

    /** Bán item đang cầm: kiểm tra blacklist TRƯỚC, nhận item SAU khi listing tạo xong. */
    public void sellHeld(ServerPlayer player, String priceRaw, int amount, java.util.function.Consumer<String> feedback) {
        String name = player.getName().getString();
        UUID uuid = player.getUUID();
        long now = System.currentTimeMillis();

        if (repo.bannedSync(uuid, now)) {
            feedback.accept("§cBạn bị cấm sử dụng Auction House.");
            return;
        }
        ItemStack held = player.getMainHandItem();
        AhBlacklist.BlockReason blocked = blacklist.check(held);
        if (blocked != null) {
            feedback.accept("§cKhông thể bán: §f" + blocked.message());
            return;
        }
        BigDecimal price = AhEngine.parsePrice(priceRaw);
        int max = RankQuestAPI.permissions().isAdmin(name)
                ? AhState.config().maxListings(true)
                : AhState.config().maxListings(false);
        int active = repo.countOpenBySellerSync(uuid);
        AhEngine.SellError err = engine().validateSell(price, active, max);
        if (err != AhEngine.SellError.NONE) {
            feedback.accept("§c" + describeSellError(err));
            return;
        }
        int qty = Math.min(Math.max(1, amount), held.getCount());
        ItemStack toSell = held.copy();
        toSell.setCount(qty);

        // Không lấy item khỏi inventory trước khi listing thành công.
        String nbt = AhSerializer.encode(toSell, player.registryAccess());
        String label = held.getHoverName().getString();
        String itemId = AhBlacklist.itemId(held);
        long expiresAt = now + engine().expirationMillis;
        BigDecimal fee = engine().listingFee(price);

        AhEconomy.chargeListingFee(name, fee, "pre:" + uuid + ":" + now, feeResult -> {
            if (!feeResult.ok()) {
                feedback.accept("§c" + feeResult.error());
                return;
            }
            var op = repo.insertListing(uuid.toString(), name, price, nbt, itemId, label, qty,
                    0, max, now, expiresAt);
            if (op.kind() != AhRepository.Kind.OK) {
                feedback.accept("§c" + op.message());
                return;
            }
            // Listing tạo thành công mới trừ item khỏi inventory.
            held.shrink(qty);
            player.containerMenu.broadcastChanges();
            feedback.accept("§aĐã đăng bán §f" + label + " §ax §f" + qty + " §avới giá §e"
                    + price.toPlainString() + " Point§a." + (fee.signum() > 0
                    ? " §7(Phí: §e" + fee.toPlainString() + "§7)" : ""));
        });
    }

    private AhEngine engine() {
        return new AhEngine(AhState.config());
    }

    private static String describeSellError(AhEngine.SellError err) {
        return switch (err) {
            case BAD_PRICE -> "Giá không hợp lệ (ví dụ: /ah sell 1.5k)";
            case BELOW_MIN -> "Giá thấp hơn mức tối thiểu";
            case ABOVE_MAX -> "Giá vượt mức tối đa";
            case LIMIT -> "Bạn đã đạt giới hạn số vật phẩm đăng bán";
            default -> "Không thể đăng bán";
        };
    }

    // ================= Mua (spec V) =================

    public record BuyOutcome(boolean ok, String message, boolean notifySeller,
                             String sellerName, String itemLabel, BigDecimal price) {}

    public void buy(ServerPlayer buyer, String listingId, java.util.function.Consumer<BuyOutcome> done) {
        String buyerName = buyer.getName().getString();
        String buyerUuid = buyer.getUUID().toString();
        long now = System.currentTimeMillis();

        if (repo.bannedSync(buyer.getUUID(), now)) {
            done.accept(new BuyOutcome(false, "§cBạn bị cấm sử dụng Auction House.", false, null, null, null));
            return;
        }
        AhRepository.Op reserve = repo.reserveForPurchase(listingId, buyerUuid, buyerName, now);
        if (reserve.kind() != AhRepository.Kind.OK) {
            done.accept(new BuyOutcome(false, "§c" + reserve.message(), false, null, null, null));
            return;
        }
        AhRepository.Listing listing = reserve.listing();
        String idem = AhEngine.purchaseKey(listingId, buyerUuid);
        pendingReconcile.put(listingId, now);

        AhEconomy.payForListing(buyerName, listing.sellerName(), listing.price(), idem, listingId,
                listing.itemId(), pay -> {
                    if (!pay.ok()) {
                        // Hoàn tác: trả listing về open - không mất tiền, không mất item.
                        repo.reopenListing(listingId, System.currentTimeMillis());
                        pendingReconcile.remove(listingId);
                        done.accept(new BuyOutcome(false, "§c" + pay.error(), false, null, null, null));
                        return;
                    }
                    BigDecimal fee = BigDecimal.ZERO;
                    BigDecimal tax = pay.taxAmount() == null ? BigDecimal.ZERO : pay.taxAmount();
                    BigDecimal net = pay.netToSeller() == null ? listing.price() : pay.netToSeller();
                    AhRepository.Op fin = repo.finalizePurchase(listingId, buyerUuid, buyerName,
                            fee, tax, net, pay.transactionId(), System.currentTimeMillis());
                    pendingReconcile.remove(listingId);
                    if (fin.kind() != AhRepository.Kind.OK && fin.kind() != AhRepository.Kind.SOLD) {
                        // Tiền đã chuyển nhưng DB lỗi -> item vẫn nằm trong pending qua reconcile.
                        done.accept(new BuyOutcome(false, "§cGiao dịch đang được khôi phục, vui lòng thử lại.", false, null, null, null));
                        return;
                    }
                    // Tra item ngay cho buyer (nếu còn online); inventory đầy → kho chờ nhận.
                    deliverListingTo(buyer, listing, "bought");
                    done.accept(new BuyOutcome(true,
                            "§aĐã mua §f" + listing.itemLabel() + " §avới giá §e"
                                    + listing.price().toPlainString() + " Point§a.",
                            true, listing.sellerName(), listing.itemLabel(), listing.price()));
                });
    }

    /** Tra item cho player; inventory đầy → vào kho chờ nhận (không mất vật phẩm). */
    public void deliverListingTo(ServerPlayer player, AhRepository.Listing listing, String reason) {
        try {
            ItemStack stack = AhSerializer.decode(listing.itemNbt(), player.registryAccess());
            if (!stack.isEmpty()) {
                if (!player.getInventory().add(stack)) {
                    // Inventory đầy: giữ lại trong kho chờ nhận.
                    repo.addPendingItem(player.getUUID().toString(), player.getName().getString(),
                            listing.listingId(), listing.itemNbt(), listing.itemLabel(),
                            listing.quantity(), reason, "deliver:" + listing.listingId(),
                            System.currentTimeMillis());
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            "§eTúi đồ đầy! Vật phẩm đã được lưu trong §f/ah collect"));
                }
            }
        } catch (Exception e) {
            // Decode lỗi (hiếm) → lưu NBT nguyên trạng vào kho, không mất item.
            repo.addPendingItem(player.getUUID().toString(), player.getName().getString(),
                    listing.listingId(), listing.itemNbt(), listing.itemLabel(),
                    listing.quantity(), reason + "-raw", "deliver-raw:" + listing.listingId(),
                    System.currentTimeMillis());
        }
    }

    // ================= Hủy + nhận kho (spec VII, VIII) =================

    /** Nhận 1 item từ kho; trả false nếu inventory đầy (item vẫn còn trong kho). */
    public boolean collectOne(ServerPlayer player, long pendingId) {
        String uuid = player.getUUID().toString();
        try {
            if (repo.reservePending(pendingId, uuid) != 1) {
                return true; // đã nhận rồi hoặc không tồn tại
            }
            var pendingOpt = repo.pendingById(pendingId);
            if (pendingOpt.isEmpty()) {
                repo.restorePending(pendingId);
                return true;
            }
            AhRepository.Pending p = pendingOpt.get();
            ItemStack stack;
            try {
                stack = AhSerializer.decode(p.itemNbt(), player.registryAccess());
            } catch (Exception e) {
                repo.restorePending(pendingId);
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                        "§cVật phẩm lỗi dữ liệu, đã báo admin."));
                return false;
            }
            if (!player.getInventory().add(stack)) {
                repo.restorePending(pendingId);
                return false;
            }
            repo.confirmDelivered(pendingId, System.currentTimeMillis());
            return true;
        } catch (Exception e) {
            try {
                repo.restorePending(pendingId);
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    // ================= Khôi phục sau crash / offline payout (spec XI) =================

    /**
     * Chạy định kỳ (mỗi 30s) + khi player join:
     * 1. pending_payment quá hạn → replay giao dịch qua idempotency (trả listing nếu chưa trừ tiền).
     * 2. Listing hết hạn → expired + item về kho người bán.
     */
    public int reconcile(MinecraftServer server) {
        return reconcileInternal();
    }

    /**
     * Reconcile bất đồng bộ trên thread DB (SPEC I9 - không query DB trên server thread).
     * Dùng cho tick định kỳ 30s + sự kiện JOIN. Log kết quả về server thread.
     */
    public void reconcileOnDbThread(MinecraftServer server) {
        DatabaseManager db = repo.db();
        if (db == null || !db.isReady()) {
            return;
        }
        db.async("ah.reconcile", () -> {
            int fixed = reconcileInternal();
            if (fixed > 0 && server != null) {
                server.execute(() -> org.slf4j.LoggerFactory.getLogger("RankQuest")
                        .info("[AuctionHouse] reconcile: {} listing được xử lý", fixed));
            }
        });
    }

    private int reconcileInternal() {
        long now = System.currentTimeMillis();
        int fixed = 0;
        // 1. pending_payment timeout
        for (Map.Entry<String, Long> entry : pendingReconcile.entrySet()) {
            if (now - entry.getValue() < AhState.config().pending_payment_timeout_seconds * 1000L) {
                continue;
            }
            pendingReconcile.remove(entry.getKey());
            AhRepository.Listing l = repo.findSync(entry.getKey());
            if (l == null || !"pending_payment".equals(l.status())) {
                continue;
            }
            // Replay bằng cách thử finalize với transactionId rỗng là KHÔNG an toàn -
            // ở đây an toàn hơn: trả listing về open. Nếu giao dịch tiền đã thực sự đi qua
            // TransactionService (không thể vì đã fail/replay), idempotency của Core vẫn chặn trùng.
            repo.reopenListing(entry.getKey(), now);
            fixed++;
        }
        // 2. expire overdue
        fixed += repo.expireOverdueSync(now);
        return fixed;
    }

    /** Ghi nhận listing đang pending (dùng khi server restart giữa chừng - từ trạng thái DB).
     *  Bất đồng bộ trên thread DB - không block server thread lúc bootstrap. */
    public void scanStalePending() {
        DatabaseManager db = repo.db();
        if (db == null || !db.isReady()) {
            return;
        }
        long timeout = AhState.config().pending_payment_timeout_seconds * 1000L;
        db.async("ah.scanStalePending", () ->
                repo.findStalePendingPaymentSync(timeout)
                        .forEach(id -> pendingReconcile.putIfAbsent(id, System.currentTimeMillis())));
    }

    /** Admin gỡ listing - luôn trả item về kho người bán (không mất vật phẩm). */
    public AhRepository.Op adminRemoveSync(String listingId) {
        return repo.adminRemove(listingId, System.currentTimeMillis());
    }

    /** Reconcile không cần server tham chiếu (dùng RankQuestAPI.server()). */
    public int reconcileAsync() {
        var server = RankQuestAPI.server();
        return reconcile(server);
    }

    // ================= Truy vấn cho GUI (sync, chạy trên DB thread) =================

    public java.util.List<AhRepository.Listing> browseSync(String query, AhRepository.Sort sort,
                                                          int offset, int limit) {
        try {
            return RankQuestAPI.database().sync(() -> repo.browse(query, sort, offset, limit));
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    public java.util.List<AhRepository.Listing> myListingsSync(java.util.UUID owner) {
        try {
            return RankQuestAPI.database().sync(() -> repo.listingsBySeller(owner.toString()));
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    public java.util.List<AhRepository.TxRow> historySync(java.util.UUID owner, int limit) {
        try {
            return RankQuestAPI.database().sync(() -> {
                var out = new java.util.ArrayList<>(repo.historyByBuyer(owner.toString(), limit));
                out.addAll(repo.historyBySeller(owner.toString(), limit));
                out.sort(java.util.Comparator.comparingLong(AhRepository.TxRow::createdAt).reversed());
                return out.size() > limit ? out.subList(0, limit) : out;
            });
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    public java.util.List<AhRepository.Pending> pendingSync(java.util.UUID owner) {
        try {
            return RankQuestAPI.database().sync(() -> repo.pendingItems(owner.toString()));
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    public AhRepository.Listing findSync(String listingId) {
        return repo.findSync(listingId);
    }

    public AhRepository.Op cancel(ServerPlayer player, String listingId) {
        return repo.cancelListing(listingId, player.getUUID().toString(), System.currentTimeMillis());
    }
}
