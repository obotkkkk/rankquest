package com.rankquest;

import net.minecraft.server.MinecraftServer;
import java.util.Map;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.api.event.EventBus;
import com.rankquest.command.CommandRegistry;
import com.rankquest.command.CoreAdminCommands;
import com.rankquest.command.CoreCommands;
import com.rankquest.command.ResetCommands;
import com.rankquest.command.RqHelpCommands;
import com.rankquest.command.TaxCommands;
import com.rankquest.config.ConfigManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.DefaultEconomyService;
import com.rankquest.economy.EconomyManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.module.ModuleManager;
import com.rankquest.permission.PermissionManager;
import com.rankquest.pet.CorePetService;
import com.rankquest.pet.PetConfig;
import com.rankquest.player.PlayerManager;
import com.rankquest.scheduler.SchedulerManager;
import com.rankquest.storage.AccountStore;
import com.rankquest.storage.StorageManager;
import com.rankquest.tax.TaxManager;
import com.rankquest.transaction.TransactionManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-core: config, permission, SQLite, kinh te Point, va cac service tap trung
 * (transaction, tax, event, module, player, pet, storage, scheduler).
 *
 * <p>Cac module phu chi doc qua {@link RankQuestAPI}; khong tu mo DB, khong tu tinh thue
 * hay tu cong/tru so du.</p>
 */
public final class RankQuestMod implements ModInitializer {

    public static final String MOD_ID = "rankquest-core";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static RankQuestMod instance;

    private final ConfigManager config;
    private final PermissionManager permissions;
    private final DatabaseManager database;
    private final EconomyManager economy;
    private final ServerBankManager bank;

    private SimpleEventBus eventBus;
    private SchedulerManager scheduler;
    private ModuleManager modules;
    private TaxManager taxes;
    private TransactionManager transactions;
    private DefaultEconomyService economyService;
    private PlayerManager players;
    private CorePetService pets;
    private StorageManager storage;
    private com.rankquest.tax.IncomeTaxService incomeTax;

    public RankQuestMod() {
        var configDir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        this.config = new ConfigManager(configDir);
        this.permissions = new PermissionManager(config);
        this.database = new DatabaseManager(configDir);
        this.economy = new EconomyManager(database);
        this.bank = new ServerBankManager(database);
    }

    public static RankQuestMod get() {
        return instance;
    }

    private static final Object BOOT_LOCK = new Object();
    private static volatile boolean initializing;

    /**
     * Khoi tao Core ngay lap tuc neu chua co. Dung khi module khac goi API truoc entrypoint
     * cua rankquest-core (Fabric khong bao dam thu tu entrypoint giua cac mod).
     */
    public static void bootstrap() {
        synchronized (BOOT_LOCK) {
            if (RankQuestAPI.isReady() || initializing) {
                return;
            }
            new RankQuestMod().onInitialize();
        }
    }

    @Override
    public void onInitialize() {
        registerChatArrivalDebug();
        synchronized (BOOT_LOCK) {
            if (RankQuestAPI.isReady()) {
                // mot module khac da kich hoat khoi tao truoc - khong dang ky lai
                return;
            }
            initializing = true;
            try {
                initializeLocked();
            } finally {
                initializing = false;
            }
        }
    }

    private void initializeLocked() {
        instance = this;

        config.load();
        LOGGER.info("[RankQuest] config: {} admin, {} bot", config.adminCount(), config.botCount());
        database.init();

        RankQuestAPI.init(config, permissions, database, economy);
        wireServices();

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            RankQuestAPI.setServer(server);
            modules.fireServerReady();
            startWatchdog(server);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            CoreCommands.register(dispatcher);
            CoreAdminCommands.register();
            TaxCommands.register();
            ResetCommands.register();
            RqHelpCommands.register();
            CommandRegistry.install(dispatcher);
        });

        // Thue TNCN dinh ky: thu mot lan moi 3 ngay, kiem tra khi nguoi choi vao server.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (incomeTax == null) {
                return;
            }
            try {
                incomeTax.onJoin(handler.getPlayer());
            } catch (Throwable t) {
                LOGGER.warn("[RankQuest] khong thu duoc TNCN khi {} vao server: {}",
                        handler.getPlayer().getName().getString(), t.toString());
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            scheduler.tick(server.getTickCount());
            if (server.getTickCount() % 200 == 0) {
                pets.pruneCooldowns();
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOGGER.info("[RankQuest] server stopping - flush DB ({} tac vu dang cho)",
                    database.pendingTasks());
            modules.fireServerStopping();
            database.close();
        });

        LOGGER.info("[RankQuest] core khoi dong xong (api v{}, schema v{}, {} service)",
                RankQuestAPI.API_VERSION, storage.schemaVersion(), 9);
    }

    /**
     * v1.13.7 WATCHDOG: phát hiện thread chính TREO (không tick > 60s khi server còn
     * chạy) và ghi stack trace vào log — chẩn đoán triệu chứng "đã vào game nhưng không
     * chat/không xử lý gì, log im lặng". Chạy từ thread daemon riêng nên VẦN GHI LOG
     * KỂ CẢ KHI SERVER THREAD ĐÃ TREO.
     */
    private void startWatchdog(MinecraftServer server) {
        final java.util.concurrent.atomic.AtomicLong lastTickMs =
                new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK
                .register(s -> lastTickMs.set(System.currentTimeMillis()));
        Thread watchdog = new Thread(() -> {
            long lastReported = 0;
            while (!server.isStopped()) {
                try {
                    Thread.sleep(30_000L);
                } catch (InterruptedException e) {
                    return;
                }
                long stalled = System.currentTimeMillis() - lastTickMs.get();
                // v1.13.15 FIX false alarm: Carpet tạm dừng tick khi server TRỐNG người
                // ("Server empty for 60 seconds, pausing") — đó là chủ ý, không phải treo.
                // Chỉ cảnh báo khi CÓ người chơi online mà server vẫn không tick.
                boolean pausedEmpty = server.getPlayerCount() == 0;
                if (pausedEmpty && stalled > 60_000L) {
                    if (System.currentTimeMillis() - lastReported >= 3_600_000L) {
                        lastReported = System.currentTimeMillis();
                        LOGGER.info("[RankQuest] server trống người - Carpet tạm dừng tick (không phải treo).");
                    }
                    continue;
                }
                if (stalled > 60_000L && System.currentTimeMillis() - lastReported >= 60_000L) {
                    lastReported = System.currentTimeMillis();
                    LOGGER.error("[RankQuest] WATCHDOG: SERVER THREAD KHÔNG TICK {}s — stack trace:",
                            stalled / 1000);
                    for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
                        Thread t = e.getKey();
                        String name = t.getName();
                        boolean interesting = name.equals("Server thread")
                                || name.contains("rankquest")
                                || name.contains("Netty Server IO")
                                || name.contains("Worker-Main");
                        if (!interesting || e.getValue().length == 0) {
                            continue;
                        }
                        StringBuilder sb = new StringBuilder("  [" + name + "] state=" + t.getState());
                        int frames = Math.min(20, e.getValue().length);
                        for (int i = 0; i < frames; i++) {
                            sb.append("\n      at ").append(e.getValue()[i]);
                        }
                        LOGGER.error(sb.toString());
                    }
                }
            }
        }, "rankquest-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        LOGGER.info("[RankQuest] watchdog da bat (phat hien thread chinh treo > 60s).");
    }

    /**
     * v1.13.7 CHAT-DEBUG: listener ĐẦU TIÊN ghi nhận MỌI tin chat đến server. Nếu người
     * chơi gõ chat mà dòng này KHÔNG xuất hiện trong log => tin nhắn chưa tới server
     * (client/network/Floodgate), không phải mod nuốt. XÓA SAU KHI CHẨN ĐOÁN xong.
     */
    private void registerChatArrivalDebug() {
        try {
            net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_CHAT_MESSAGE
                    .register((message, sender, params) -> {
                        String content = message.signedContent();
                        LOGGER.info("[CHATDBG arrival] nhan chat tu {} : {}",
                                sender.getName().getString(),
                                content == null ? "(null)" : content.substring(0,
                                        Math.min(40, content.length())));
                        return true; // luôn cho đi tiếp - chỉ quan sát
                    });
        } catch (Throwable t) {
            LOGGER.warn("[RankQuest] khong dang ky duoc chat-debug: {}", t.toString());
        }
    }

    /** Tao va dang ky cac service tap trung sau khi DB san sang. */
    private void wireServices() {
        eventBus = new SimpleEventBus();
        scheduler = new SchedulerManager(database);
        modules = new ModuleManager(database, eventBus);
        taxes = new TaxManager(database, eventBus);
        AccountStore accounts = new AccountStore(database, economy, bank);
        transactions = new TransactionManager(database, economy, bank, taxes, eventBus, scheduler,
                taxes.currency().id());
        economyService = new DefaultEconomyService(database, accounts, transactions, taxes);
        players = new PlayerManager(database);
        pets = new CorePetService(database, eventBus, scheduler, PetConfig.load());
        storage = new StorageManager(database);
        incomeTax = new com.rankquest.tax.IncomeTaxService(database, economy, taxes, eventBus,
                transactions);

        RankQuestAPI.initServices(eventBus, modules, taxes, transactions, economyService,
                players, pets, storage, scheduler, incomeTax);
        // Cho phep TaxService goi nguoc ten -> UUID (khi tinh mang) va kiem tra pet active.
        taxes.setPlayerIdResolver(players::uuidOf);
        taxes.modifierManager().setActivePetResolver(uuid -> pets.activePetIdOf(uuid));

        // Module rank (hoac module khac) co the goi taxes.setPermissionResolver(...)
        // de cap node quyen mien thue; mac dinh chi danh sach players trong config/DB
        // duoc mien thue.
        LOGGER.info("[RankQuest] core services ready (tax {}, currency {}, {} danh muc thue)",
                taxes.globallyEnabled() ? "BAT" : "TAT",
                taxes.currency().displayName(), taxes.categories().size());
    }

    /** Cac service noi bo (dung cho test/chan doan). */
    public EventBus events() {
        return eventBus;
    }
}
