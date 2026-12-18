package com.rankquest.veso;

import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test DB that cho module ve so: muc tieu ngay luu lai, ve sinh item ngay luc mua,
 * bitmask da cao, tra thuong 1 lan, va quy may chu thieu tien.
 */
class VesoTest {

    private static final String JOK = "jok";
    private static final String UUID_JOK = "uuid-jok";

    private static DatabaseManager openDb(Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        return db;
    }

    private static VesoConfig config() {
        VesoConfig cfg = new VesoConfig();
        cfg.normalize();
        return cfg;
    }

    // ---------------- muc tieu ngay ----------------

    @Test
    void dailyTargetsPersistAndAreNotRegenerated(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            VesoManager m = new VesoManager(db, new EconomyManager(db), new ServerBankManager(db),
                    config(), new Random(1));
            String today = m.todayKey();
            VesoRepository.Day first = db.sync(() -> {
                m.repository().ensureSchemaDirect();
                return m.repository().dayDirect(today, new Random(1));
            });
            assertNotNull(first);
            assertEquals(7, first.targets().length);
            for (String item : first.targets()) {
                assertTrue(VesoItems.contains(item), "Muc tieu phai lay tu pool: " + item);
            }

            // "Restart": manager/repository moi tren cung file DB -> phai tra ve dung day cu
            VesoManager again = new VesoManager(db, new EconomyManager(db), new ServerBankManager(db),
                    config(), new Random(999));
            VesoRepository.Day reloaded = db.sync(() ->
                    again.repository().dayDirect(today, new Random(999)));
            assertEquals(VesoMath.join(first.targets()), VesoMath.join(reloaded.targets()),
                    "Khoi dong lai khong duoc sinh lai muc tieu");

            // Ngay khac -> day khac (khong dung chung muc tieu)
            VesoRepository.Day other = db.sync(() ->
                    again.repository().dayDirect("2000-01-01", new Random(5)));
            assertEquals("2000-01-01", other.day());
            assertEquals(7, other.targets().length);
        } finally {
            db.close();
        }
    }

    // ---------------- mua ve ----------------

    @Test
    void purchaseDeductsPointsCreditsBankAndPersistsSevenHiddenItems(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(3));
            eco.addDecimalSync(JOK, new BigDecimal("100"), "test.seed", "seed:1", "test");

            VesoManager.PurchaseResult result = db.sync(() -> m.purchaseDirect(JOK, UUID_JOK));
            assertTrue(result.ok(), "Mua ve phai thanh cong: " + result.error());
            assertNotNull(result.ticketId());

            assertEquals(0, new BigDecimal("80").compareTo(eco.balanceDecimalSync(JOK)),
                    "Phai tru dung 20 Point");
            assertEquals(0, new BigDecimal("20").compareTo(bank.balanceDecimalSync()),
                    "20 Point phai vao quy may chu");

            VesoRepository.Ticket ticket = db.sync(() ->
                    m.repository().findTicketDirect(result.ticketId()));
            assertNotNull(ticket);
            assertEquals(7, ticket.items().length);
            assertFalse(ticket.claimed());
            assertEquals(0, ticket.revealedMask());
            assertEquals(m.todayKey(), ticket.day());
            for (String item : ticket.items()) {
                assertTrue(VesoItems.contains(item));
            }
            assertEquals(1, db.sync(() ->
                    m.repository().countTicketsDirect(UUID_JOK, m.todayKey())),
                    "Ve phai duoc ghi ngay luc mua");
        } finally {
            db.close();
        }
    }

    @Test
    void purchaseFailsWithoutEnoughPointsAndUnlimitedTicketsAreAllowed(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(4));

            VesoManager.PurchaseResult poor = db.sync(() -> m.purchaseDirect("ngheo", "uuid-ngheo"));
            assertFalse(poor.ok(), "Khong du Point thi khong duoc phat ve");
            assertNull(poor.ticketId());
            assertEquals(0, BigDecimal.ZERO.compareTo(eco.balanceDecimalSync("ngheo")));

            // Han muc khong gioi han: mua 5 ve lien tiep chi can du Point
            eco.addDecimalSync("giau", new BigDecimal("1000"), "test.seed", "seed:2", "test");
            for (int i = 0; i < 5; i++) {
                VesoManager.PurchaseResult ok = db.sync(() -> m.purchaseDirect("giau", "uuid-giau"));
                assertTrue(ok.ok(), "Ve thu " + (i + 1) + " phai mua duoc: " + ok.error());
            }
            assertEquals(0, new BigDecimal("900").compareTo(eco.balanceDecimalSync("giau")));
            assertEquals(0, new BigDecimal("100").compareTo(bank.balanceDecimalSync()));
            assertEquals(5, db.sync(() ->
                    m.repository().countTicketsDirect("uuid-giau", m.todayKey())));
        } finally {
            db.close();
        }
    }

    // ---------------- cao ve ----------------

    @Test
    void revealOnlyChangesMaskAndNeverRegeneratesItems(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(5));
            eco.addDecimalSync(JOK, new BigDecimal("100"), "test.seed", "seed:3", "test");
            String ticketId = db.sync(() -> m.purchaseDirect(JOK, UUID_JOK)).ticketId();
            VesoRepository.Ticket before = db.sync(() ->
                    m.repository().findTicketDirect(ticketId));

            VesoManager.RevealResult reveal = db.sync(() -> m.revealDirect(ticketId, UUID_JOK, 2));
            assertTrue(reveal.ok(), reveal.error());
            assertEquals(true, VesoMath.isRevealed(reveal.mask(), 2));
            assertEquals(before.items()[2], reveal.itemId(), "Item cao ra phai dung item da luu");

            VesoRepository.Ticket after = db.sync(() ->
                    m.repository().findTicketDirect(ticketId));
            assertEquals(VesoMath.join(before.items()), VesoMath.join(after.items()),
                    "Cao ve khong duoc sinh lai item");
            assertEquals(reveal.mask(), after.revealedMask());

            // Cao lai o da cao -> bi tu choi
            VesoManager.RevealResult twice = db.sync(() -> m.revealDirect(ticketId, UUID_JOK, 2));
            assertFalse(twice.ok());

            // Nguoi khac khong cao duoc ve nay
            VesoManager.RevealResult other = db.sync(() -> m.revealDirect(ticketId, "uuid-khac", 3));
            assertFalse(other.ok());
        } finally {
            db.close();
        }
    }

    // ---------------- nhan thuong ----------------

    @Test
    void claimPaysFullRewardOnceAndDeductsFromBank(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(6));
            eco.addDecimalSync(JOK, new BigDecimal("100"), "test.seed", "seed:4", "test");
            String ticketId = db.sync(() -> m.purchaseDirect(JOK, UUID_JOK)).ticketId();
            VesoRepository.Ticket ticket = db.sync(() ->
                    m.repository().findTicketDirect(ticketId));

            // Ep muc tieu ngay = dung 7 item cua ve -> 7/7
            db.sync(() -> m.repository().replaceDayDirect(m.todayKey(), ticket.items()));
            bank.setDecimalSync(new BigDecimal("3000000"), "test.seed", "seed:bank", "test");

            VesoManager.ClaimResult claim = db.sync(() ->
                    m.claimDirect(JOK, UUID_JOK, ticketId, new VesoManager.Deficit[1]));
            assertTrue(claim.ok(), claim.error());
            assertEquals(7, claim.matches());
            assertEquals(2_000_000L, claim.reward());
            assertEquals(0, new BigDecimal("2000080").compareTo(eco.balanceDecimalSync(JOK)),
                    "Nhan du 2.000.000 Point");
            assertEquals(0, new BigDecimal("1000000").compareTo(bank.balanceDecimalSync()),
                    "Quy may chu bi tru dung so da tra");
            assertTrue(db.sync(() -> m.repository().findTicketDirect(ticketId)).claimed());

            // Nhan lan 2 -> khong tra them Point
            VesoManager.ClaimResult second = db.sync(() ->
                    m.claimDirect(JOK, UUID_JOK, ticketId, new VesoManager.Deficit[1]));
            assertFalse(second.ok(), "Ve da nhan thuong thi khong tra lan 2");
            assertEquals(0, new BigDecimal("2000080").compareTo(eco.balanceDecimalSync(JOK)));
        } finally {
            db.close();
        }
    }

    @Test
    void claimWithZeroMatchPaysNothing(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(8));
            eco.addDecimalSync(JOK, new BigDecimal("100"), "test.seed", "seed:5", "test");
            String ticketId = db.sync(() -> m.purchaseDirect(JOK, UUID_JOK)).ticketId();
            VesoRepository.Ticket ticket = db.sync(() ->
                    m.repository().findTicketDirect(ticketId));

            Set<String> hidden = new HashSet<>(List.of(ticket.items()));
            List<String> targets = new ArrayList<>();
            for (String item : VesoItems.pool()) {
                if (!hidden.contains(item)) {
                    targets.add(item);
                    if (targets.size() == 7) {
                        break;
                    }
                }
            }
            db.sync(() -> m.repository().replaceDayDirect(m.todayKey(),
                    targets.toArray(new String[0])));

            VesoManager.ClaimResult claim = db.sync(() ->
                    m.claimDirect(JOK, UUID_JOK, ticketId, new VesoManager.Deficit[1]));
            assertTrue(claim.ok(), claim.error());
            assertEquals(0, claim.matches());
            assertEquals(0L, claim.reward());
            assertEquals(0, new BigDecimal("80").compareTo(eco.balanceDecimalSync(JOK)),
                    "Khong trung thi khong cong Point");
        } finally {
            db.close();
        }
    }

    @Test
    void claimStillPaysFullRewardWhenBankIsShortAndReportsDeficit(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(9));
            eco.addDecimalSync(JOK, new BigDecimal("100"), "test.seed", "seed:6", "test");
            String ticketId = db.sync(() -> m.purchaseDirect(JOK, UUID_JOK)).ticketId();
            VesoRepository.Ticket ticket = db.sync(() ->
                    m.repository().findTicketDirect(ticketId));
            db.sync(() -> m.repository().replaceDayDirect(m.todayKey(), ticket.items()));

            // Quy may chu ve 0 (sau khi mua ve da cong 20, dat lai 0 de mo phong thieu tien)
            bank.setDecimalSync(BigDecimal.ZERO, "test.reset", "seed:bank0", "test");
            assertEquals(0, BigDecimal.ZERO.compareTo(bank.balanceDecimalSync()));

            VesoManager.Deficit[] deficit = new VesoManager.Deficit[1];
            VesoManager.ClaimResult claim = db.sync(() ->
                    m.claimDirect(JOK, UUID_JOK, ticketId, deficit));
            assertTrue(claim.ok(), claim.error());
            assertEquals(2_000_000L, claim.reward());
            assertEquals(0, new BigDecimal("2000080").compareTo(eco.balanceDecimalSync(JOK)),
                    "Quy thieu van phai tra du thuong");
            assertEquals(0, BigDecimal.ZERO.compareTo(bank.balanceDecimalSync()),
                    "Quy khong duoc am");
            assertNotNull(deficit[0], "Phai bao thieu quy de module ghi WARN + bao admin");
            assertEquals(2_000_000L, deficit[0].payout());
            assertEquals(0, new BigDecimal("2000000").compareTo(deficit[0].deficit()));
        } finally {
            db.close();
        }
    }

    @Test
    void expiredTicketCannotBeRevealedOrClaimed(@TempDir Path dir) throws Exception {
        DatabaseManager db = openDb(dir);
        try {
            EconomyManager eco = new EconomyManager(db);
            ServerBankManager bank = new ServerBankManager(db);
            VesoManager m = new VesoManager(db, eco, bank, config(), new Random(10));
            String[] items = VesoItems.roll(new Random(11));
            String oldTicket = "veso-old-1";
            db.sync(() -> {
                m.repository().ensureSchemaDirect();
                m.repository().insertTicketDirect(new VesoRepository.Ticket(
                        oldTicket, UUID_JOK, JOK, "2000-01-01", items, 0, false, 0L));
                return null;
            });

            VesoManager.RevealResult reveal = db.sync(() -> m.revealDirect(oldTicket, UUID_JOK, 0));
            assertFalse(reveal.ok(), "Ve het han khong duoc cao");
            VesoManager.ClaimResult claim = db.sync(() ->
                    m.claimDirect(JOK, UUID_JOK, oldTicket, new VesoManager.Deficit[1]));
            assertFalse(claim.ok(), "Ve het han khong duoc nhan thuong");
            assertFalse(db.sync(() -> m.repository().findTicketDirect(oldTicket)).claimed());
        } finally {
            db.close();
        }
    }
}
