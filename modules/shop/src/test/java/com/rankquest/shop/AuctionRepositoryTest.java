package com.rankquest.shop;

import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AuctionRepositoryTest {
    private record Fixture(DatabaseManager db, AuctionRepository repo, AtomicLong uptime) {}

    private Fixture fixture(@TempDir Path dir) throws Exception {
        DatabaseManager db=new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        AtomicLong uptime=new AtomicLong(100);
        AuctionRepository repo=new AuctionRepository(db,new AuctionEngine(uptime::get));
        repo.registerMigrations();
        CountDownLatch ready=new CountDownLatch(1);
        db.async("auction.test.ready",ready::countDown);
        assertTrue(ready.await(10,TimeUnit.SECONDS));
        return new Fixture(db,repo,uptime);
    }

    @Test void listingLimitIsFive(@TempDir Path dir) throws Exception {
        Fixture f=fixture(dir);
        for(int i=0;i<5;i++) {
            AuctionRepository.Operation op=f.repo().createListing("seller",new BigDecimal("10"),"{\"id\":\"test\"}",1_700_000_000L);
            assertEquals(AuctionRepository.ResultKind.OK,op.kind());
        }
        assertEquals(AuctionRepository.ResultKind.LIMIT,
                f.repo().createListing("seller",new BigDecimal("10"),"{\"id\":\"test\"}",1_700_000_000L).kind());
        f.db().close();
    }

    @Test void expiryMovesOpenListingToExpired(@TempDir Path dir) throws Exception {
        Fixture f=fixture(dir);
        AuctionRepository.Operation created=f.repo().createListing("seller",new BigDecimal("10"),"{\"id\":\"test\"}",1_700_000_000L);
        f.uptime().set(AuctionEngine.EXPIRY_SECONDS+101);
        f.db().sync(() -> {
            f.repo().expireDirect(f.uptime().get(),1_700_000_001L);
            return null;
        });
        AuctionRepository.Listing listing=f.db().sync(() -> f.repo().findForTest(created.listing().id()));
        assertEquals("expired",listing.status());
        f.db().close();
    }

    @Test void atomicPurchaseTaxNetAndSelfPurchase(@TempDir Path dir) throws Exception {
        Fixture f=fixture(dir);
        f.db().sync(() -> {
            try(PreparedStatement ps=f.db().connection().prepareStatement(
                    "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) VALUES(?,1000,'1000',1), (?,1000,'1000',1)")) {
                ps.setString(1,"buyer"); ps.setString(2,"seller"); ps.executeUpdate();
            }
            return null;
        });
        AuctionRepository.Operation created=f.repo().createListing("seller",new BigDecimal("100"),"{\"id\":\"test\"}",1_700_000_000L);
        String id=created.listing().id();
        assertEquals(AuctionRepository.ResultKind.SELF,f.repo().purchase(id,"seller","key-seller",1_700_000_001L).kind());
        AuctionRepository.Operation bought=f.repo().purchase(id,"buyer","key-buyer",1_700_000_001L);
        assertEquals(AuctionRepository.ResultKind.OK,bought.kind());
        assertEquals(new BigDecimal("5.00"),bought.tax());
        assertEquals(new BigDecimal("95.00"),bought.net());
        assertEquals(AuctionRepository.ResultKind.OK,
                f.repo().purchase(id,"buyer","key-buyer",1_700_000_002L).kind());
        f.db().sync(() -> {
            try(PreparedStatement ps=f.db().connection().prepareStatement("SELECT balance_decimal FROM points_balance WHERE player_name=?")) {
                ps.setString(1,"buyer");
                try(var rs=ps.executeQuery()) { assertTrue(rs.next()); assertEquals("900",rs.getString(1)); }
                ps.setString(1,"seller");
                try(var rs=ps.executeQuery()) { assertTrue(rs.next()); assertEquals("1095.00",rs.getString(1)); }
            }
            return null;
        });
        f.db().close();
    }

    @Test void soldListingCannotBeCancelledAndClaimIsIdempotent(@TempDir Path dir) throws Exception {
        Fixture f=fixture(dir);
        f.db().sync(() -> {
            try(PreparedStatement ps=f.db().connection().prepareStatement(
                    "INSERT INTO points_balance(player_name,balance,balance_decimal,updated_at) VALUES('buyer',1000,'1000',1)")) { ps.executeUpdate(); }
            return null;
        });
        AuctionRepository.Operation created=f.repo().createListing("seller",new BigDecimal("10"),"{\"id\":\"test\"}",1_700_000_000L);
        assertEquals(AuctionRepository.ResultKind.OK,
                f.repo().purchase(created.listing().id(),"buyer","key-buyer",1_700_000_001L).kind());
        assertEquals(AuctionRepository.ResultKind.SOLD,
                f.repo().cancel(created.listing().id(),"seller",1_700_000_002L).kind());
        assertEquals(1,f.repo().claimListingSync("buyer",created.listing().id(),1_700_000_003L));
        assertEquals(0,f.repo().claimListingSync("buyer",created.listing().id(),1_700_000_004L));
        f.db().close();
    }
}
