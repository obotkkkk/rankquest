package com.rankquest.quest;

import com.rankquest.api.RankQuestAPI;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-quest: 36 nhiem vu ngay (4 loai x 3 do kho x 3), chong trung 7 ngay,
 * toi da 3 quest active, deadline + phat, GUI /quest.
 */
public final class RankQuestQuest implements ModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static QuestManager manager;

    private int tickCounter = 0;
    private String lastDay = QuestManager.today();

    public static QuestManager manager() {
        if (manager == null) {
            initManager();
        }
        return manager;
    }

    /** Khoi tao tre: khong phu thuoc thu tu entrypoint cua core. */
    private static synchronized void initManager() {
        if (manager != null) {
            return;
        }
        var configDir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
        QuestTemplates templates = QuestTemplates.load(configDir);
        manager = new QuestManager(RankQuestAPI.database(), RankQuestAPI.economy(), templates);
        LOGGER.info("[RankQuest] quest manager san sang ({} mẫu nhiệm vụ)", templates.size());
    }

    @Override
    public void onInitialize() {
        QuestCommands.register();
        QuestEvents.register();

        // manager chi tao khi core da san sang (SERVER_STARTED chay sau moi entrypoint)
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            manager().ensureRotationAsync();
            manager().pruneHistory();
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                manager().expireFor(handler.getPlayer().getName().getString()));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            String name = handler.getPlayer().getName().getString();
            QuestEvents.flush(name);
            QuestHud.removeAll(name);
        });

        // Moi 60 giay: kiem tra het han cho nguoi dang online + dam bao rotation con du
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            // quang duong / so lan nhay: tich luy moi tick, ghi DB moi 5 giay
            QuestEvents.tick(server);
            // bossbar chi can quet 1 lan/giay (truoc day chay moi tick -> ton CPU/GC vo ich)
            if (server.getTickCount() % 20 == 0) {
                QuestHud.tick();
            }
            if (server.getTickCount() % 100 == 0) {
                manager().flushProgress();
            }

            // sang ngay moi (00:00 gio VN) -> reset nhiem vu
            String day = QuestManager.today();
            if (!day.equals(lastDay)) {
                lastDay = day;
                manager().rolloverNewDay();
            }

            tickCounter++;
            if (tickCounter < 20 * 60) {
                return;
            }
            tickCounter = 0;
            manager().ensureRotationAsync();
            for (var player : server.getPlayerList().getPlayers()) {
                manager().expireFor(player.getName().getString());
            }
        });

        LOGGER.info("[RankQuest] module quest da nap");
    }
}
