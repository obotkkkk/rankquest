package com.rankquest.auctionhouse;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test repository với SQLite thật (theo pattern của shop module).
 * Che phủ: reserve atomic (2 người mua), idempotency finalize, expiry → kho chờ,
 * cancel trả item, admin remove.
 */
class AhRepositoryTest {

    private record Fixture(DatabaseManager db, AhRepository repo) {}

    private Fixture fixture(@TempDir Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        AhRepository repo = new AhRepository(db);
        repo.registerMigrations();
        CountDownLatch ready = new CountDownLatch(1);
        db.async("ah.test.ready", ready::countDown);
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        return new Fixture(db, repo);
    }

    private AhRepository.Op insert(Fixture f, String sellerUuid, String sellerName,
                                   long now, long expiresAt) throws Exception {
        return f.db().sync(() -> f.repo().insertListing(sellerUuid, sellerName,
                new BigDecimal("100"), "{\"id\":\"minecraft:diamond\"}", "minecraft:diamond",
                "Kim cương", 1, 0, 10, now, expiresAt));
    }

    @Test void createListingRespectsLimit(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        for (int i = 0; i < 10; i++) {
            var op = f.db().sync(() -> f.repo().insertListing("uuid-seller", "seller",
                    new BigDecimal("100"), "{}", "minecraft:stone", "Đá", 1, 0, 10, now, now + 1000));
            assertEquals(AhRepository.Kind.OK, op.kind(), "listing " + i);
        }
        var overLimit = f.db().sync(() -> f.repo().insertListing("uuid-seller", "seller",
                new BigDecimal("100"), "{}", "minecraft:stone", "Đá", 1, 0, 10, now, now + 1000));
        assertEquals(AhRepository.Kind.LIMIT, overLimit.kind());
        f.db().close();
    }

    @Test void reserveIsAtomicSecondBuyerGetsSold(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        AhRepository.Op created = insert(f, "uuid-a", "Alice", now, now + 100_000);
        assertEquals(AhRepository.Kind.OK, created.kind());

        // Tự mua chính mình bị chặn (trước khi ai khác khóa)
        var selfBuy = f.db().sync(() -> f.repo().reserveForPurchase(
                created.listing().listingId(), "uuid-a", "Alice", now));
        assertEquals(AhRepository.Kind.SELF, selfBuy.kind());

        AhRepository.Op first = f.db().sync(() -> f.repo().reserveForPurchase(
                created.listing().listingId(), "uuid-b", "Bob", now));
        assertEquals(AhRepository.Kind.OK, first.kind());

        // Buyer thứ hai với CÙNG listing -> bị chặn (không mua trùng)
        AhRepository.Op second = f.db().sync(() -> f.repo().reserveForPurchase(
                created.listing().listingId(), "uuid-c", "Carol", now));
        assertEquals(AhRepository.Kind.SOLD, second.kind());
        f.db().close();
    }

    @Test void finalizePurchaseIsIdempotentByTransactionId(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        var created = insert(f, "uuid-a", "Alice", now, now + 100_000);
        f.db().sync(() -> f.repo().reserveForPurchase(created.listing().listingId(), "uuid-b", "Bob", now));

        String txId = "tx-abc";
        var first = f.db().sync(() -> f.repo().finalizePurchase(created.listing().listingId(),
                "uuid-b", "Bob", BigDecimal.ZERO, new BigDecimal("0.5"), new BigDecimal("99.5"), txId, now));
        assertEquals(AhRepository.Kind.OK, first.kind());
        assertEquals("sold", first.listing().status());

        // Gọi lại với cùng transactionId (crash recovery) -> không tạo transaction thứ 2
        var replay = f.db().sync(() -> f.repo().finalizePurchase(created.listing().listingId(),
                "uuid-b", "Bob", BigDecimal.ZERO, new BigDecimal("0.5"), new BigDecimal("99.5"), txId, now));
        assertEquals(AhRepository.Kind.OK, replay.kind());

        int txCount = f.db().sync(() -> {
            try (var ps = f.db().connection().prepareStatement("SELECT COUNT(*) FROM auction_transactions WHERE transaction_id=?")) {
                ps.setString(1, txId);
                try (var rs = ps.executeQuery()) { rs.next(); return rs.getInt(1); }
            }
        });
        assertEquals(1, txCount, "không được ghi transaction 2 lần");
        f.db().close();
    }

    @Test void failedPaymentReopensListing(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        var created = insert(f, "uuid-a", "Alice", now, now + 100_000);
        f.db().sync(() -> f.repo().reserveForPurchase(created.listing().listingId(), "uuid-b", "Bob", now));
        assertTrue(f.db().sync(() -> f.repo().reopenListing(created.listing().listingId(), now + 1)));
        var listing = f.db().sync(() -> f.repo().findDirect(created.listing().listingId()));
        assertEquals("open", listing.status(), "listing phải trở về open sau khi thanh toán lỗi");
        // Mua lại được sau reopen
        var reBuy = f.db().sync(() -> f.repo().reserveForPurchase(created.listing().listingId(), "uuid-b", "Bob", now + 2));
        assertEquals(AhRepository.Kind.OK, reBuy.kind());
        f.db().close();
    }

    @Test void expirySendsItemToSellerPendingBox(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        var created = insert(f, "uuid-a", "Alice", now, now + 1000);
        int expired = f.db().sync(() -> f.repo().expireOverdue(now + 2000));
        assertEquals(1, expired);
        var listing = f.db().sync(() -> f.repo().findDirect(created.listing().listingId()));
        assertEquals("expired", listing.status());
        var pending = f.db().sync(() -> f.repo().pendingItems("uuid-a"));
        assertEquals(1, pending.size());
        assertEquals("expired", pending.get(0).reason());
        // expire lần nữa KHÔNG nhân đôi item trong kho (claim_key unique)
        f.db().sync(() -> f.repo().expireOverdue(now + 3000));
        var pendingAgain = f.db().sync(() -> f.repo().pendingItems("uuid-a"));
        assertEquals(1, pendingAgain.size());
        f.db().close();
    }

    @Test void cancelReturnsItemOnceAndCollectIsSingleShot(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        var created = insert(f, "uuid-a", "Alice", now, now + 100_000);
        var cancelled = f.db().sync(() -> f.repo().cancelListing(created.listing().listingId(), "uuid-a", now + 1));
        assertEquals(AhRepository.Kind.OK, cancelled.kind());

        // Người khác không huỷ được listing người khác
        var created2 = insert(f, "uuid-b", "Bob", now, now + 100_000);
        var evilCancel = f.db().sync(() -> f.repo().cancelListing(created2.listing().listingId(), "uuid-a", now + 1));
        assertEquals(AhRepository.Kind.NOT_FOUND, evilCancel.kind());

        // Collect đúng 1 lần: reserve -> confirm -> reserve lại phải thất bại
        var pending = f.db().sync(() -> f.repo().pendingItems("uuid-a"));
        assertEquals(1, pending.size());
        long pid = pending.get(0).pendingId();
        assertEquals(1, f.db().sync(() -> f.repo().reservePending(pid, "uuid-a")));
        assertTrue(f.db().sync(() -> f.repo().confirmDelivered(pid, now + 2)));
        assertEquals(0, f.db().sync(() -> f.repo().reservePending(pid, "uuid-a")),
                "không nhận được item 2 lần");
        f.db().close();
    }

    @Test void adminRemoveReturnsItemToSeller(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        var created = insert(f, "uuid-a", "Alice", now, now + 100_000);
        var removed = f.db().sync(() -> f.repo().adminRemove(created.listing().listingId(), now + 1));
        assertEquals(AhRepository.Kind.OK, removed.kind());
        assertEquals("removed", removed.listing().status());
        var pending = f.db().sync(() -> f.repo().pendingItems("uuid-a"));
        assertEquals(1, pending.size(), "item phải trả về kho người bán, không biến mất");
        f.db().close();
    }

    @Test void browseSearchAndSort(@TempDir Path dir) throws Exception {
        Fixture f = fixture(dir);
        long now = 1_700_000_000L;
        f.db().sync(() -> f.repo().insertListing("uuid-a", "Alice", new BigDecimal("300"),
                "{}", "minecraft:diamond", "Kim cương", 1, 0, 10, now, now + 100_000));
        f.db().sync(() -> f.repo().insertListing("uuid-b", "Bob", new BigDecimal("100"),
                "{}", "minecraft:dirt", "Đất", 5, 0, 10, now, now + 100_000));
        f.db().sync(() -> f.repo().insertListing("uuid-c", "Carol", new BigDecimal("200"),
                "{}", "minecraft:diamond", "Kim cương hiếm", 2, 0, 10, now, now + 100_000));

        List<AhRepository.Listing> all = f.db().sync(() -> f.repo().browse(null, AhRepository.Sort.PRICE_ASC, 0, 10));
        assertEquals(3, all.size());
        assertEquals(new BigDecimal("100"), all.get(0).price());
        assertEquals(new BigDecimal("300"), all.get(2).price());

        List<AhRepository.Listing> found = f.db().sync(() -> f.repo().browse("kim cương", AhRepository.Sort.NEWEST, 0, 10));
        assertEquals(2, found.size(), "tìm kiếm không phân biệt hoa/thường");

        List<AhRepository.Listing> paged = f.db().sync(() -> f.repo().browse(null, AhRepository.Sort.PRICE_ASC, 1, 1));
        assertEquals(1, paged.size());
        assertEquals(new BigDecimal("200"), paged.get(0).price());
        f.db().close();
    }
}
