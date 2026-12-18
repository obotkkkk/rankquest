package com.rankquest;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.event.CoreEvent;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.api.module.ModuleLifecycle;
import com.rankquest.api.tax.TaxContext;
import com.rankquest.db.DatabaseManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.module.ModuleManager;
import com.rankquest.tax.TaxConfig;
import com.rankquest.tax.TaxManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test event bus, module registry va extension API. */
class ModuleAndEventTest {

    // ---------------- event bus ----------------

    @Test
    void subscribeAndUnsubscribeWork() {
        EventBus bus = new SimpleEventBus();
        AtomicInteger count = new AtomicInteger();
        EventBus.EventSubscription subscription = bus.subscribe(CoreEvents.BalanceChangedEvent.class,
                event -> count.incrementAndGet());

        bus.post(new CoreEvents.BalanceChangedEvent("player_wallet:jok", BigDecimal.ZERO,
                BigDecimal.ONE, "test", "tx"));
        assertEquals(1, count.get());
        assertEquals(1, bus.listenerCount(CoreEvents.BalanceChangedEvent.class));

        subscription.unsubscribe();
        bus.post(new CoreEvents.BalanceChangedEvent("player_wallet:jok", BigDecimal.ZERO,
                BigDecimal.ONE, "test", "tx"));
        assertEquals(1, count.get());
        assertEquals(0, bus.listenerCount(CoreEvents.BalanceChangedEvent.class));
    }

    @Test
    void cancellableEventsReportCancellation() {
        EventBus bus = new SimpleEventBus();
        bus.subscribe(CoreEvents.BeforeTaxCalculationEvent.class,
                event -> event.cancel("policy"));
        CoreEvents.BeforeTaxCalculationEvent event = bus.post(
                new CoreEvents.BeforeTaxCalculationEvent(TaxContext.of("shop_buy", BigDecimal.TEN)));
        assertTrue(bus.isCancelled(event));
        assertEquals("policy", event.reason());
    }

    @Test
    void recursiveEventsAreGuarded() {
        EventBus bus = new SimpleEventBus();
        AtomicInteger depth = new AtomicInteger();
        bus.subscribe(CoreEvents.TransactionFailedEvent.class, event -> {
            if (depth.incrementAndGet() < 50) {
                bus.post(event);
            }
        });
        // khong duoc stack overflow: chan sau MAX_DEPTH cap
        bus.post(new CoreEvents.TransactionFailedEvent(null, "loop"));
        assertTrue(depth.get() <= 10, "phai chan de quy, depth=" + depth.get());
    }

    @Test
    void brokenListenerDoesNotBreakOthers() {
        EventBus bus = new SimpleEventBus();
        AtomicInteger count = new AtomicInteger();
        bus.subscribe(CoreEvents.TaxCalculatedEvent.class, event -> {
            throw new IllegalStateException("boom");
        });
        bus.subscribe(CoreEvents.TaxCalculatedEvent.class, event -> count.incrementAndGet());
        bus.post(new CoreEvents.TaxCalculatedEvent(TaxContext.of("shop_buy", BigDecimal.TEN), null));
        assertEquals(1, count.get());
    }

    // ---------------- module registry ----------------

    @Test
    void moduleRegistrationValidatesDependencies(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        ModuleManager modules = new ModuleManager(db, new SimpleEventBus());

        assertFalse(modules.register(ModuleDescriptor.builder("pet-mod", "1.0.0")
                .requires("missing-module").build()), "thieu dependency bat buoc phai bi tu choi");

        assertTrue(modules.register(ModuleDescriptor.builder("pet-mod", "1.0.0")
                .optional("khong-co-module-nay").build()),
                "optional dependency thieu van duoc dang ky");

        assertFalse(modules.register(ModuleDescriptor.builder("pet-mod", "2.0.0").build()),
                "trung id phai bi tu choi");
        assertTrue(modules.isRegistered("pet-mod"));
        assertTrue(modules.isRegistered("rankquest-core"), "core luon duoc coi la da dang ky");
        assertEquals(1, modules.modules().size());
        db.close();
    }

    @Test
    void moduleLifecycleHooksRunInOrder(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        ModuleManager modules = new ModuleManager(db, new SimpleEventBus());
        AtomicInteger registered = new AtomicInteger();
        AtomicInteger ready = new AtomicInteger();
        AtomicInteger stopping = new AtomicInteger();
        modules.register(ModuleDescriptor.builder("lifecycle-mod", "1")
                .lifecycle(new ModuleLifecycle() {
                    @Override
                    public void onRegistered(com.rankquest.api.module.ModuleService service) {
                        registered.incrementAndGet();
                    }

                    @Override
                    public void onServerReady() {
                        ready.incrementAndGet();
                    }

                    @Override
                    public void onServerStopping() {
                        stopping.incrementAndGet();
                    }
                })
                .build());
        assertEquals(1, registered.get());
        modules.fireServerReady();
        modules.fireServerStopping();
        assertEquals(1, ready.get());
        assertEquals(1, stopping.get());
        db.close();
    }

    @Test
    void serviceRegistryResolvesByType(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        ModuleManager modules = new ModuleManager(db, new SimpleEventBus());
        String fake = "service-instance";
        modules.registerService("demo", String.class, fake);
        assertTrue(modules.service("demo", String.class).isPresent());
        assertEquals(fake, modules.requireService("demo", String.class));
        assertTrue(modules.service("demo", Integer.class).isEmpty(),
                "type khac khong duoc tra ve");
        modules.unregisterService("demo", String.class);
        assertTrue(modules.service("demo", String.class).isEmpty());
        db.close();
    }

    @Test
    void moduleRegistrationFiresEvent(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        SimpleEventBus bus = new SimpleEventBus();
        ModuleManager modules = new ModuleManager(db, bus);
        AtomicInteger events = new AtomicInteger();
        bus.subscribe(CoreEvents.ModuleRegisteredEvent.class, event -> events.incrementAndGet());
        modules.register(ModuleDescriptor.builder("event-mod", "1.0").build());
        assertEquals(1, events.get());
        db.close();
    }

    // ---------------- extension API ----------------

    @Test
    void customTaxCategoryRegisteredThroughService(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        TaxConfig config = new TaxConfig();
        config.enabled = true;
        config.normalize();
        TaxManager taxes = new TaxManager(db, new SimpleEventBus(), config);
        String id = taxes.registerCategory("bang hoi", "test");
        assertEquals("bang_hoi", id);
        taxes.setEnabled(id, true, "test");
        taxes.setRate(id, new BigDecimal("2.5"), "test");
        assertTrue(taxes.calculate(TaxContext.of(id, new BigDecimal("200"))).applied());
        db.close();
    }

    @Test
    void apiVersionAdvertisesServicesAndStaysBackwardCompatible() {
        assertTrue(RankQuestAPI.API_VERSION >= 3);
        RankQuestAPI.requireApi(2); // module cu (truyna/taixiu) van hop le
        assertFalse(RankQuestAPI.isServiceReady(), "chua init thi chua co service");
        CoreEvent event = new CoreEvents.ModuleRegisteredEvent("x", "1", 3, false);
        assertEquals("ModuleRegisteredEvent", event.eventName());
        assertFalse(event.cancellable());
    }
}
