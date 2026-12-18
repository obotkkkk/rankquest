package com.rankquest;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.tax.IncomeTaxRecord;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxModifier;
import com.rankquest.api.tax.TaxModifierProvider;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.scheduler.SchedulerManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.tax.IncomeTaxService;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import com.rankquest.transaction.TransactionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Thue TNCN dinh ky tren so du: 3 ngay thu mot lan, thu khi vao server, co lich su
 * cho GUI /thue (ngay thu, so thue, so du con lai).
 */
class IncomeTaxTest {

    private static final UUID JOK = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final long DAY = 86_400_000L;

    private record Env(DatabaseManager db, EconomyManager economy, ServerBankManager bank,
                       TaxManager taxes, IncomeTaxService service, AtomicLong clock,
                       TransactionManager tx) {
    }

    private static TaxConfig config() {
        TaxConfig config = new TaxConfig();
        config.enabled = true;
        config.defaults.clear();
        config.defaults.put(TaxCategory.INCOME_TAX, new TaxConfig.Rule(true, "progressive",
                0.0, "0", "0", "0", false, "receiver", "500000"));
        config.income_tax.interval_days = 3;
        config.income_tax.minimum_balance = "500000";
        config.pet_tax.enabled = true;
        config.pet_tax.maximum_reduction = 50.0;
        config.normalize();
        return config;
    }

    private static Env env(Path dir) throws Exception {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        EconomyManager economy = new EconomyManager(db);
        ServerBankManager bank = new ServerBankManager(db);
        SimpleEventBus events = new SimpleEventBus();
        SchedulerManager scheduler = new SchedulerManager(db);
        TaxManager taxes = new TaxManager(db, events, config());
        taxes.setPlayerIdResolver(name -> JOK);
        AccountStore accounts = new AccountStore(db, economy, bank);
        TransactionManager tx = new TransactionManager(db, economy, bank, taxes, events, scheduler,
                "point");
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        IncomeTaxService service = new IncomeTaxService(db, economy, taxes, events, tx,
                clock::get);
        return new Env(db, economy, bank, taxes, service, clock, tx);
    }

    @Test
    void firstJoinStartsTheClockWithoutCharging(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("1000000"), "seed", "seed:1", "test");
        var assessment = env.service().assess("jok");
        assertTrue(assessment.skipped(), "lan dau chi ghi nhan, chua thu");
        assertEquals(0, new BigDecimal("1000000").compareTo(
                env.economy().balanceDecimalSync("jok")));
        assertTrue(env.service().history("jok", 10).isEmpty());
        assertNotNull(env.service().nextDueAt("jok"));
        env.db().close();
    }

    @Test
    void chargesOnceEveryThreeDaysOnBalance(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("2000000"), "seed", "seed:2", "test");
        env.service().assess("jok"); // ghi nhan ky dau
        env.clock().addAndGet(3 * DAY + 1000L);

        var first = env.service().assess("jok");
        assertTrue(first.collected(), first.message());
        // 500k x 0% + 500k x 5% + 1.000k x 12% = 145.000
        assertEquals(0, new BigDecimal("145000").compareTo(first.record().finalTax()));
        assertEquals(0, new BigDecimal("1855000").compareTo(
                env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("1855000").compareTo(first.record().balanceAfter()));

        // Vao lai trong cung ky: khong thu lan 2
        var again = env.service().assess("jok");
        assertTrue(again.skipped(), "cung ky khong duoc thu lai");
        assertEquals(0, new BigDecimal("1855000").compareTo(
                env.economy().balanceDecimalSync("jok")));

        // Sau 3 ngay nua moi thu tiep
        env.clock().addAndGet(3 * DAY);
        var second = env.service().assess("jok");
        assertTrue(second.collected());
        List<IncomeTaxRecord> history = env.service().history("jok", 10);
        assertEquals(2, history.size(), "GUI /thue: moi lan thu la mot o");
        assertTrue(history.get(0).assessedAt() >= history.get(1).assessedAt(),
                "moi nhat truoc");
        env.db().close();
    }

    @Test
    void belowThresholdIsNotCharged(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("400000"), "seed", "seed:3", "test");
        env.service().assess("jok");
        env.clock().addAndGet(3 * DAY);
        var assessment = env.service().assess("jok");
        assertTrue(assessment.skipped());
        assertEquals(0, new BigDecimal("400000").compareTo(
                env.economy().balanceDecimalSync("jok")));
        env.db().close();
    }

    @Test
    void petModifierReducesIncomeTax(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.taxes().registerModifierProvider("pet", new TaxModifierProvider() {
            @Override
            public String providerId() {
                return "pet";
            }

            @Override
            public Collection<TaxModifier> getModifiers(UUID playerId) {
                return List.of(new TaxModifier("pet:owl:tax", TaxCategory.INCOME_TAX,
                        new BigDecimal("0.20"), 10, "pet:owl", true, null, false));
            }
        });
        env.economy().addDecimalSync("jok", new BigDecimal("2000000"), "seed", "seed:4", "test");
        env.service().assess("jok");
        env.clock().addAndGet(3 * DAY);
        var assessment = env.service().assess("jok");
        assertTrue(assessment.collected(), assessment.message());
        assertEquals(0, new BigDecimal("145000").compareTo(assessment.record().originalTax()));
        assertEquals(0, new BigDecimal("29000").compareTo(assessment.record().reduction()),
                "Pet giam 20% tren so thue goc");
        assertEquals(0, new BigDecimal("116000").compareTo(assessment.record().finalTax()));
        assertEquals(List.of("pet:owl:tax"), assessment.record().modifierSources());
        env.db().close();
    }

    @Test
    void taxGoesThroughLedgerAndRouting(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("2000000"), "seed", "seed:5", "test");
        env.service().assess("jok");
        env.clock().addAndGet(3 * DAY);
        var assessment = env.service().assess("jok");
        assertTrue(assessment.collected());

        var stats = env.taxes().stats("jok", 1);
        assertEquals(1, stats.entries());
        assertEquals(0, new BigDecimal("145000").compareTo(stats.category(TaxCategory.INCOME_TAX)));
        // routing 70/30 tren thue thuc thu
        assertEquals(0, new BigDecimal("101500").compareTo(stats.serverBank()));
        assertEquals(0, new BigDecimal("43500").compareTo(stats.burn()));
        assertEquals(0, new BigDecimal("101500").compareTo(env.bank().balanceDecimalSync()),
                "70% thue TNCN vao quy server");
        env.db().close();
    }

    @Test
    void duplicatePeriodDoesNotDoubleChargeAfterRestart(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.economy().addDecimalSync("jok", new BigDecimal("1000000"), "seed", "seed:6", "test");
        env.service().assess("jok");
        env.clock().addAndGet(3 * DAY);
        assertTrue(env.service().assess("jok").collected());

        // "restart": service moi tren cung DB, cung dong ho
        IncomeTaxService restarted = new IncomeTaxService(env.db(), env.economy(), env.taxes(),
                new SimpleEventBus(), env.tx(), env.clock()::get);
        var again = restarted.assess("jok");
        assertTrue(again.skipped(), "khong thu lai sau restart");
        assertFalse(restarted.history("jok", 10).isEmpty());
        env.db().close();
    }

    @Test
    void periodIntervalIsConfigurableAndUsedByGuiData(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        env.taxes().setIncomeTaxIntervalDays(7, "test");
        assertEquals(7L * DAY, env.service().periodMillis());
        env.economy().addDecimalSync("jok", new BigDecimal("1000000"), "seed", "seed:7", "test");
        env.service().assess("jok");
        env.clock().addAndGet(3 * DAY);
        assertTrue(env.service().assess("jok").skipped(), "chua du 7 ngay");
        env.clock().addAndGet(4 * DAY);
        assertTrue(env.service().assess("jok").collected());
        env.db().close();
    }

    @Test
    void infoExposesBracketsAndMinimum(@TempDir Path dir) throws Exception {
        Env env = env(dir);
        var info = env.service().info();
        assertEquals(3, info.get("intervalDays"));
        assertTrue(String.valueOf(info.get("brackets")).contains("5%"));
        assertEquals("500000", info.get("minimum"));
        // 1.600.000: 500k x 0% + 500k x 5% (25.000) + 600k x 12% (72.000) = 97.000
        assertEquals(0, new BigDecimal("97000").compareTo(
                env.taxes().calculate(new com.rankquest.api.tax.TaxContext(
                        TaxCategory.INCOME_TAX, new BigDecimal("1600000"), 1, null, null,
                        "tax", "jok", java.util.Map.of())).taxAmount()));
        env.db().close();
    }
}
