package com.rankquest;

import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.DefaultEconomyService;
import com.rankquest.economy.EconomyManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.scheduler.SchedulerManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import com.rankquest.transaction.TransactionManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test TransactionService: atomic, idempotent, co thue, khong double-pay, balance nhat quan. */
class TransactionServiceTest {

    private record Env(DatabaseManager db, EconomyManager economy, ServerBankManager bank,
                       SimpleEventBus events, TransactionManager tx, TaxManager taxes,
                       DefaultEconomyService eco) {
    }

    private static TaxConfig taxConfig(boolean enabled) {
        TaxConfig config = new TaxConfig();
        config.enabled = enabled;
        config.currency.decimals = 2;
        config.rounding = "HALF_UP";
        config.defaults.clear();
        config.defaults.put(TaxCategory.SHOP_BUY,
                new TaxConfig.Rule(true, "percentage", 3.0, "0", "0", "0", false, "payer"));
        config.defaults.put(TaxCategory.SHOP_SELL,
                new TaxConfig.Rule(true, "percentage", 1.0, "0", "0", "0", false, "receiver"));
        config.defaults.put(TaxCategory.TRANSFER,
                new TaxConfig.Rule(false, "percentage", 0, "0", "0", "0", false, "payer"));
        config.normalize();
        return config;
    }

    private static Env env(Path dir, boolean taxEnabled) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        EconomyManager economy = new EconomyManager(db);
        ServerBankManager bank = new ServerBankManager(db);
        SimpleEventBus events = new SimpleEventBus();
        SchedulerManager scheduler = new SchedulerManager(db);
        TaxManager taxes = new TaxManager(db, events, taxConfig(taxEnabled));
        AccountStore accounts = new AccountStore(db, economy, bank);
        TransactionManager tx = new TransactionManager(db, economy, bank, taxes, events, scheduler,
                taxes.currency().id());
        DefaultEconomyService eco = new DefaultEconomyService(db, accounts, tx, taxes);
        return new Env(db, economy, bank, events, tx, taxes, eco);
    }

    @Test
    void playerTransferMovesMoneyOnce(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("5000"), "seed", "seed:1", "test");
        env.economy().addDecimalSync("alice", BigDecimal.ZERO, "seed", "seed:2", "test");

        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("500"))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.NONE)
                .reason("test")
                .idempotencyKey("tx:transfer:1")
                .build());

        assertTrue(result.ok(), result.error());
        assertEquals(0, new BigDecimal("4500").compareTo(env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("500").compareTo(env.economy().balanceDecimalSync("alice")));
        assertNotNull(result.transactionId());
        assertEquals(0, result.originalAmount().compareTo(new BigDecimal("500")));
        assertEquals(0, result.taxAmount().compareTo(BigDecimal.ZERO));
        assertTrue(env.tx().getTransaction(result.transactionId()).isPresent());
        env.db().close();
    }

    @Test
    void insufficientBalanceDoesNotChangeAnything(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("ngheo", new BigDecimal("10"), "seed", "seed:3", "test");

        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("ngheo"))
                .to(AccountRef.serverTreasury())
                .amount(new BigDecimal("100"))
                .type(TransactionType.SHOP_BUY)
                .reason("test")
                .idempotencyKey("tx:poor:1")
                .build());

        assertFalse(result.ok());
        assertTrue(result.error().contains("không đủ") || result.error().contains("Số dư"),
                result.error());
        assertEquals(0, new BigDecimal("10").compareTo(env.economy().balanceDecimalSync("ngheo")));
        assertTrue(env.tx().getTransaction(result.transactionId()).isEmpty(),
                "giao dich that bai khong duoc ghi lich su");
        env.db().close();
    }

    @Test
    void duplicateIdempotencyKeyReplaysWithoutPayingTwice(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("1000"), "seed", "seed:4", "test");

        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("100"))
                .type(TransactionType.TRANSFER)
                .reason("duplicate")
                .idempotencyKey("tx:dup:1")
                .build();

        TransactionResult first = env.tx().execute(request);
        TransactionResult second = env.tx().execute(request);

        assertTrue(first.ok() && second.ok());
        assertFalse(first.replay());
        assertTrue(second.replay(), "lan 2 phai la replay");
        assertEquals(0, new BigDecimal("900").compareTo(env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("100").compareTo(env.economy().balanceDecimalSync("alice")));
        env.db().close();
    }

    @Test
    void shopBuyChargesTaxExactlyOnceAndCreditsTreasuries(@TempDir Path dir) {
        Env env = env(dir, true);
        env.economy().addDecimalSync("jok", new BigDecimal("5000"), "seed", "seed:5", "test");
        env.bank().setDecimalSync(new BigDecimal("100000"), "seed", "seed:bank", "test");

        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.serverTreasury())
                .amount(new BigDecimal("1344"))
                .quantity(1)
                .type(TransactionType.SHOP_BUY)
                .taxCategory(TaxCategory.SHOP_BUY)
                .reason("shop buy")
                .idempotencyKey("tx:shop:buy:1")
                .meta("item", "minecraft:diamond")
                .build());

        assertTrue(result.ok(), result.error());
        assertTrue(result.taxCharged());
        assertEquals(0, new BigDecimal("40.32").compareTo(result.taxAmount()));
        assertEquals(0, new BigDecimal("1384.32").compareTo(result.paidBySource()));
        assertEquals(0, new BigDecimal("3615.68").compareTo(env.economy().balanceDecimalSync("jok")));
        // Routing 70/30: quy server nhan 70% thue, 30% burn, quy thue trung gian ve 0.
        assertEquals(0, new BigDecimal("28.22").compareTo(result.taxServerBank()));
        assertEquals(0, new BigDecimal("12.10").compareTo(result.taxBurn()));
        assertEquals(0, new BigDecimal("101372.22").compareTo(env.bank().balanceDecimalSync()),
                "quy server = gia goc + 70% thue");
        assertEquals(0, BigDecimal.ZERO.compareTo(
                env.eco().getBalance(AccountRef.taxTreasury())), "quy thue trung gian ve 0");

        // goi lai cung idempotency key -> khong thu thue lan 2
        env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.serverTreasury())
                .amount(new BigDecimal("1344"))
                .type(TransactionType.SHOP_BUY)
                .taxCategory(TaxCategory.SHOP_BUY)
                .reason("shop buy")
                .idempotencyKey("tx:shop:buy:1")
                .build());
        assertEquals(0, new BigDecimal("3615.68").compareTo(env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("101372.22").compareTo(env.bank().balanceDecimalSync()));
        env.db().close();
    }

    @Test
    void shopSellPaysNetAfterReceiverTax(@TempDir Path dir) {
        Env env = env(dir, true);
        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .to(AccountRef.playerWallet("jok"))
                .amount(new BigDecimal("1300"))
                .quantity(1)
                .type(TransactionType.SHOP_SELL)
                .taxCategory(TaxCategory.SHOP_SELL)
                .taxSide("receiver")
                .reason("shop sell")
                .idempotencyKey("tx:shop:sell:1")
                .build());

        assertTrue(result.ok(), result.error());
        assertEquals(0, new BigDecimal("13").compareTo(result.taxAmount()));
        assertEquals(0, new BigDecimal("1287").compareTo(env.economy().balanceDecimalSync("jok")));
        assertEquals(0, new BigDecimal("9.10").compareTo(result.taxServerBank()));
        assertEquals(0, new BigDecimal("3.90").compareTo(result.taxBurn()));
        assertEquals(0, new BigDecimal("9.10").compareTo(env.bank().balanceDecimalSync()),
                "70% thue vao quy server");
        env.db().close();
    }

    @Test
    void taxDisabledKeepsLegacyAmounts(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("2000"), "seed", "seed:6", "test");
        TransactionResult buy = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.serverTreasury())
                .amount(new BigDecimal("1344"))
                .type(TransactionType.SHOP_BUY)
                .taxCategory(TaxCategory.SHOP_BUY)
                .reason("buy")
                .idempotencyKey("tx:notax:buy")
                .build());
        assertTrue(buy.ok(), buy.error());
        assertFalse(buy.taxCharged());
        assertEquals(0, new BigDecimal("656").compareTo(env.economy().balanceDecimalSync("jok")));

        TransactionResult sell = env.tx().execute(TransactionRequest.builder()
                .to(AccountRef.playerWallet("jok"))
                .amount(new BigDecimal("1300"))
                .type(TransactionType.SHOP_SELL)
                .taxCategory(TaxCategory.SHOP_SELL)
                .reason("sell")
                .idempotencyKey("tx:notax:sell")
                .build());
        assertTrue(sell.ok(), sell.error());
        assertEquals(0, new BigDecimal("1956").compareTo(env.economy().balanceDecimalSync("jok")));
        env.db().close();
    }

    @Test
    void exemptPlayerPaysNoTax(@TempDir Path dir) {
        Env env = env(dir, true);
        env.taxes().addExemption("vip", "test");
        env.economy().addDecimalSync("vip", new BigDecimal("2000"), "seed", "seed:7", "test");
        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("vip"))
                .to(AccountRef.serverTreasury())
                .amount(new BigDecimal("1344"))
                .type(TransactionType.SHOP_BUY)
                .taxCategory(TaxCategory.SHOP_BUY)
                .reason("buy exempt")
                .idempotencyKey("tx:exempt:1")
                .build());
        assertTrue(result.ok(), result.error());
        assertFalse(result.taxCharged());
        assertEquals(0, new BigDecimal("656").compareTo(env.economy().balanceDecimalSync("vip")));
        env.db().close();
    }

    @Test
    void beforeTransactionEventCanCancel(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("1000"), "seed", "seed:8", "test");
        env.events().subscribe(CoreEvents.BeforeTransactionEvent.class,
                event -> event.cancel("policy"));
        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("100"))
                .type(TransactionType.TRANSFER)
                .reason("cancelled")
                .idempotencyKey("tx:cancel:1")
                .build());
        assertFalse(result.ok());
        assertEquals("policy", result.error());
        assertEquals(0, new BigDecimal("1000").compareTo(env.economy().balanceDecimalSync("jok")));
        env.db().close();
    }

    @Test
    void eventsFireAndBrokenListenerDoesNotBreakTransaction(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("1000"), "seed", "seed:9", "test");

        AtomicInteger completed = new AtomicInteger();
        List<String> balanceChanges = new ArrayList<>();
        env.events().subscribe(CoreEvents.TransactionCompletedEvent.class,
                event -> completed.incrementAndGet());
        env.events().subscribe(CoreEvents.BalanceChangedEvent.class,
                event -> balanceChanges.add(event.accountKey()));
        env.events().subscribe(CoreEvents.BeforeTransactionEvent.class,
                event -> {
                    throw new IllegalStateException("listener hong");
                });

        TransactionResult result = env.tx().execute(TransactionRequest.builder()
                .from(AccountRef.playerWallet("jok"))
                .to(AccountRef.playerWallet("alice"))
                .amount(new BigDecimal("100"))
                .type(TransactionType.TRANSFER)
                .reason("events")
                .idempotencyKey("tx:events:1")
                .build());

        assertTrue(result.ok(), "listener loi khong duoc lam hong giao dich");
        assertEquals(1, completed.get());
        assertTrue(balanceChanges.contains(AccountRef.playerWallet("jok").key()));
        env.db().close();
    }

    @Test
    void concurrentTransactionsKeepBalanceConsistent(@TempDir Path dir) throws Exception {
        Env env = env(dir, false);
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<TransactionResult> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            int index = i;
            pool.submit(() -> {
                start.await();
                TransactionResult result = env.eco().deposit(AccountRef.playerWallet("jok"),
                        new BigDecimal("10"), "concurrent", "tx:concurrent:" + index, "test");
                synchronized (results) {
                    results.add(result);
                }
                return null;
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals(threads, results.size());
        for (TransactionResult result : results) {
            assertTrue(result.ok(), result.error());
        }
        assertEquals(0, new BigDecimal(threads * 10).compareTo(
                env.economy().balanceDecimalSync("jok")));
        env.db().close();
    }

    @Test
    void invalidAmountsAreRejected(@TempDir Path dir) {
        Env env = env(dir, false);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                TransactionRequest.builder()
                        .to(AccountRef.playerWallet("jok"))
                        .amount(BigDecimal.ZERO)
                        .reason("zero")
                        .build());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                TransactionRequest.builder()
                        .to(AccountRef.playerWallet("jok"))
                        .amount(new BigDecimal("-5"))
                        .reason("negative")
                        .build());

        // builder chan gui va nhan trung nhau
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                TransactionRequest.builder()
                        .from(AccountRef.playerWallet("jok"))
                        .to(AccountRef.playerWallet("Jok"))
                        .amount(BigDecimal.TEN)
                        .build());
        env.db().close();
    }

    @Test
    void historyAndLookupWork(@TempDir Path dir) {
        Env env = env(dir, false);
        env.economy().addDecimalSync("jok", new BigDecimal("100"), "seed", "seed:10", "test");
        TransactionResult result = env.eco().deposit(AccountRef.playerWallet("jok"),
                new BigDecimal("50"), "history", "tx:history:1", "test");
        assertTrue(result.ok(), result.error());

        List<com.rankquest.api.economy.TransactionService.TransactionRecord> history =
                env.tx().playerHistory("jok", 10);
        assertFalse(history.isEmpty());
        assertEquals("tx:history:1", history.get(0).idempotencyKey());
        assertTrue(env.tx().getTransaction(result.transactionId()).isPresent());
        env.db().close();
    }
}
