package com.rankquest.thachdau.mc;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.db.DatabaseManager;
import com.rankquest.thachdau.AuditSink;
import com.rankquest.thachdau.BalanceLookup;
import com.rankquest.thachdau.DuelEngine;
import com.rankquest.thachdau.DuelEvent;
import com.rankquest.thachdau.DuelMessages;
import com.rankquest.thachdau.DuelRepository;
import com.rankquest.thachdau.PointGateway;
import com.rankquest.thachdau.SoundValidation;
import com.rankquest.thachdau.ThachDauConfig;
import com.rankquest.thachdau.ThachDauConfigStore;
import com.rankquest.util.NameKey;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Entrypoint module thach dau: noi DB, engine, lenh va su kien Minecraft. */
public final class ThachDauModule implements ModInitializer {

    public static final String MOD_ID = "rankquest-thachdau";
    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final int TICK_EVERY = 10;

    private static Path configDir;
    private static ThachDauConfigStore configStore;
    private static volatile ThachDauConfig config = new ThachDauConfig();
    private static DuelRepository repository;
    private static DuelEngine engine;
    private static DuelBars bars;
    private static MinecraftDuelNotifier notifier;
    private static volatile MinecraftServer server;
    private static volatile boolean stopping;
    private static int ticks;

    private static final Map<String, GameType> lastGameMode = new HashMap<>();

    @Override
    public void onInitialize() {
        RankQuestAPI.requireApi(2);
        configDir = FabricLoader.getInstance().getConfigDir()
                .resolve("rankquest")
                .resolve("thachdau");
        configStore = new ThachDauConfigStore(configDir);
        config = configStore.reload();
        applyConfigChecks();

        DatabaseManager db = RankQuestAPI.database();
        repository = new DuelRepository(db);
        repository.registerMigrations();

        bars = new DuelBars(() -> server, configStore::current);
        notifier = new MinecraftDuelNotifier(() -> server, configStore::current,
                RankQuestAPI.permissions(), bars);
        PointGateway points = (player, amount, reason, key, actor) ->
                RankQuestAPI.economy().addDirect(player, amount, reason, key, actor).ok();
        BalanceLookup balances = name -> RankQuestAPI.economy().balanceSyncOnDbThread(name);
        AuditSink audit = (actor, action, target, detail, result) ->
                db.audit(actor, action, target, detail, result);

        engine = new DuelEngine(repository, points, balances, configStore::current, notifier,
                audit, System::currentTimeMillis);
        TotemHook.install(name -> engine.push(new DuelEvent.TotemPop(name)));
        ThachDauCommands.register();
        registerEvents();
        LOGGER.info("[RankQuest] thachdau: da nap (enabled={}, thoi luong={} phut)",
                config.enabled, config.duel.durationMinutes);
    }

    /** Nap lai config tu dia (lenh admin). */
    public static void reloadConfig() {
        config = configStore.reload();
        applyConfigChecks();
    }

    private static void applyConfigChecks() {
        for (String warning : SoundValidation.apply(config.sounds, new MinecraftSoundIds())) {
            LOGGER.warn("[RankQuest] thachdau config: {}", warning);
        }
        for (String warning : DuelMessages.validate(config.messages)) {
            LOGGER.warn("[RankQuest] thachdau config: {}", warning);
        }
    }

    private static void registerEvents() {
        ServerLifecycleEvents.SERVER_STARTED.register(started -> {
            server = started;
            stopping = false;
            lastGameMode.clear();
            RankQuestAPI.database().async("thachdau.startup", engine::startup);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(stoppingServer -> {
            stopping = true;
            if (bars != null) {
                bars.hideAll();
            }
            DatabaseManager db = RankQuestAPI.database();
            if (!db.isReady()) {
                return;
            }
            try {
                db.sync(() -> {
                    engine.shutdownNow();
                    return null;
                });
            } catch (Exception e) {
                LOGGER.warn("[RankQuest] thach dau khong chay duoc shutdown ngay: {}", e.toString());
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(ThachDauModule::onTick);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, disconnectServer) -> {
            if (stopping) {
                return;
            }
            ServerPlayer player = handler.getPlayer();
            if (player != null) {
                engine.push(new DuelEvent.Quit(player.getName().getString()));
            }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((LivingEntity entity,
                                                       net.minecraft.world.damagesource.DamageSource source) -> {
            if (stopping || !(entity instanceof ServerPlayer player)) {
                return;
            }
            String killer = source.getEntity() instanceof ServerPlayer other
                    ? other.getName().getString() : null;
            engine.push(new DuelEvent.Death(player.getName().getString(), killer));
        });
    }

    private static void onTick(MinecraftServer current) {
        server = current;
        if (stopping) {
            return;
        }
        watchGameModes();
        ticks++;
        if (ticks % TICK_EVERY == 0) {
            RankQuestAPI.database().async("thachdau.tick", engine::tick);
        }
        if (bars != null) {
            bars.tick(current, engine.activeViews());
        }
    }

    /** Doi che do choi giua tran (sang creative/spectator) -> HOA. */
    private static void watchGameModes() {
        List<DuelEngine.ActiveView> views = engine.activeViews();
        if (views.isEmpty()) {
            if (!lastGameMode.isEmpty()) {
                lastGameMode.clear();
            }
            return;
        }
        for (DuelEngine.ActiveView view : views) {
            for (String name : new String[]{view.challenger(), view.challenged()}) {
                ServerPlayer player = DuelBars.findPlayer(server, name);
                if (player == null) {
                    lastGameMode.remove(NameKey.of(name));
                    continue;
                }
                GameType mode = player.gameMode();
                String key = NameKey.of(name);
                GameType previous = lastGameMode.put(key, mode);
                if (previous != null && previous != mode
                        && (mode == GameType.CREATIVE || mode == GameType.SPECTATOR)) {
                    engine.push(new DuelEvent.GamemodeChange(name));
                }
            }
        }
    }

    public static DuelEngine engine() {
        return engine;
    }

    public static DuelRepository repository() {
        return repository;
    }

    public static MinecraftServer server() {
        return server;
    }

    public static ThachDauConfig config() {
        return config;
    }

    public static ThachDauConfigStore configStore() {
        return configStore;
    }

    public static Path configDir() {
        return configDir;
    }

    /** Chi dung cho test/chan doan: engine khoi phuc da chay chua. */
    public static boolean isOpen() {
        return engine != null && engine.isOpen();
    }
}
