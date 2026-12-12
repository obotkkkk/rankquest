package com.rankquest;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.command.CoreCommands;
import com.rankquest.config.ConfigManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.permission.PermissionManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-core: config, permission, SQLite, kinh te Point (P1+), API cho cac module phu.
 * Cac mod khac (quest, rank, top, gacha, cosmetic...) doc qua RankQuestAPI.
 */
public final class RankQuestMod implements ModInitializer {

    public static final String MOD_ID = "rankquest-core";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static RankQuestMod instance;

    private final ConfigManager config;
    private final PermissionManager permissions;
    private final DatabaseManager database;
    private final EconomyManager economy;

    public RankQuestMod() {
        var configDir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        this.config = new ConfigManager(configDir);
        this.permissions = new PermissionManager(config);
        this.database = new DatabaseManager(configDir);
        this.economy = new EconomyManager(database);
    }

    public static RankQuestMod get() {
        return instance;
    }

    @Override
    public void onInitialize() {
        instance = this;

        config.load();
        LOGGER.info("[RankQuest] config: {} admin, {} bot", config.adminCount(), config.botCount());
        database.init();

        RankQuestAPI.init(config, permissions, database, economy);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> RankQuestAPI.setServer(server));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            CoreCommands.register(dispatcher);
            CommandRegistry.install(dispatcher);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOGGER.info("[RankQuest] server stopping - flush DB ({} tac vu dang cho)", database.pendingTasks());
            database.close();
        });

        LOGGER.info("[RankQuest] core khoi dong xong (schema v2, economy san sang)");
    }
}
