package com.rankquest.taixiu;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class TaiXiuModule implements ModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static TaiXiuConfigStore configStore;
    private static WebhookConfigStore webhookConfigStore;
    private static TaiXiuRepository repository;
    private static TaiXiuEngine engine;
    private static BetService betService;
    private static WebhookOutboxWorker webhookWorker;
    private static MinecraftTaiXiuNotifier notifier;
    private static DisplayBus display;
    private static BossbarRenderer bossbarRenderer;
    private static volatile MinecraftServer server;
    private static final AtomicBoolean gameReady = new AtomicBoolean();
    private static final AtomicInteger ticks = new AtomicInteger();

    @Override
    public void onInitialize() {
        RankQuestAPI.requireApi(2);
        repository = new TaiXiuRepository(RankQuestAPI.database());
        repository.registerMigrations();
        var configDir = FabricLoader.getInstance().getConfigDir()
                .resolve("rankquest")
                .resolve("taixiu");
        configStore = new TaiXiuConfigStore(configDir);
        webhookConfigStore = new WebhookConfigStore(configDir);
        TaiXiuConfig config = configStore.load();
        WebhookConfig webhookConfig = webhookConfigStore.load();
        auditWebhookConfig(webhookConfig);
        notifier = new MinecraftTaiXiuNotifier(() -> server, RankQuestAPI.permissions());
        display = new DisplayBus();
        bossbarRenderer = new BossbarRenderer(display);
        PointLedger points = (name, amount, reason, key, actor) ->
                RankQuestAPI.economy().addDirect(name, amount, reason, key, actor).ok();
        WebhookPayloadBuilder payloads = new WebhookPayloadBuilder(webhookConfigStore::current,
                () -> configStore.current().fairness.exposeSeed);
        WebhookTransport transport = new WebhookTransport(
                webhookConfigStore::current, new JdkHttpSender());
        engine = new TaiXiuEngine(repository, points, configStore::current, payloads,
                notifier, display, System::currentTimeMillis, new SecureRandom());
        // Thuế Tài Xỉu do Core TaxService tính (0,5% trên lợi nhuận ròng) + ghi sổ cái.
        engine.setTaxPort(new CoreTaxPort());
        betService = new BetService(repository, points, configStore::current,
                name -> RankQuestAPI.permissions().canParticipate(name),
                notifier, display, System::currentTimeMillis,
                (player, detail) -> RankQuestAPI.database().audit(
                        "taixiu", "taixiu.bet.large", player, detail, "ALERT"));
        webhookWorker = new WebhookOutboxWorker(repository, transport, webhookConfigStore::current,
                (name, task) -> RankQuestAPI.database().async(name, task),
                System::currentTimeMillis,
                (eventId, error) -> RankQuestAPI.database().audit("taixiu-webhook",
                        "taixiu.webhook.dead", eventId, error, "FAILED"),
                notifier);

        TaiXiuCommands.register();
        registerLifecycle();
        LOGGER.info("[RankQuest] module tai xiu da nap (enabled={})", config.enabled);
    }

    private static void registerLifecycle() {
        ServerLifecycleEvents.SERVER_STARTED.register(startedServer -> {
            server = startedServer;
            RankQuestAPI.database().async("taixiu.startup", () -> {
                try {
                    if (repository.moduleSchemaVersion() < 1) {
                        throw new SQLException("Tai Xiu migration is not ready");
                    }

                    TaiXiuEngine.AdvanceResult result = engine.advance();
                    if (result.status() == TaiXiuEngine.AdvanceStatus.MIGRATION_NOT_READY) {
                        throw new SQLException("Tai Xiu migration is not ready");
                    }
                    gameReady.set(true);
                    webhookWorker.start();
                    LOGGER.info("[RankQuest] Tai Xiu recovery complete ({})", result.status());
                } catch (Exception e) {
                    gameReady.set(false);
                    LOGGER.error("[RankQuest] Tai Xiu migration or startup recovery failed");
                    RankQuestAPI.database().audit("taixiu", "taixiu.startup", null,
                            "migration_or_recovery_failed", "FAILED");
                    notifier.adminAlert(TaiXiuMessages.PREFIX
                            + "§cTài Xỉu đang đóng do migration/khôi phục lỗi.");
                }
            });
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, joinedServer) ->
                bossbarRenderer.onJoin(handler.getPlayer()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, leavingServer) ->
                bossbarRenderer.onLeave(handler.getPlayer()));

        ServerTickEvents.END_SERVER_TICK.register(tickServer -> {
            bossbarRenderer.tick(tickServer);
            if (!gameReady.get() || ticks.incrementAndGet() % 20 != 0) {
                return;
            }
            RankQuestAPI.database().async("taixiu.advance", () -> {
                try {
                    engine.advance();
                } catch (Exception e) {
                    LOGGER.error("[RankQuest] Tai Xiu advance failed; next tick will retry");
                }
            });
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> {
            gameReady.set(false);
            webhookWorker.close();
            bossbarRenderer.clear();
            server = null;
        });
    }

    static void auditWebhookConfig(WebhookConfig config) {
        if (config.validationError != null) {
            RankQuestAPI.database().audit("taixiu", "taixiu.webhook.config",
                    "webhook.json", config.validationError, "FAILED");
        }
    }

    public static TaiXiuConfigStore configStore() {
        if (configStore == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return configStore;
    }

    public static WebhookConfigStore webhookConfigStore() {
        if (webhookConfigStore == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return webhookConfigStore;
    }

    public static TaiXiuRepository repository() {
        if (repository == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return repository;
    }

    public static TaiXiuEngine engine() {
        if (engine == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return engine;
    }

    public static BetService betService() {
        if (betService == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return betService;
    }

    public static WebhookOutboxWorker webhookWorker() {
        return webhookWorker;
    }

    public static DisplayBus display() {
        if (display == null) {
            throw new IllegalStateException("Tai Xiu chua khoi tao");
        }
        return display;
    }

    public static MinecraftServer server() {
        return server;
    }
}
