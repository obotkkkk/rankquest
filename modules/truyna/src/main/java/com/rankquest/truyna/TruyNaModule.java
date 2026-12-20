package com.rankquest.truyna;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.NameKey;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * rankquest-truyna: moi phien 24h boc ngau nhien 1 nguoi choi lam muc tieu truy na;
 * ai ha guc duoc nhan 10.000-20.000 Point (cau hinh trong config/rankquest/truyna/truyna.json).
 *
 * onInitialize() chi dang ky lenh + listener. Manager, DB, config duoc tao trong SERVER_STARTED.
 */
public final class TruyNaModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static TruynaManager manager;

    /** Lazy init: chi tao khi core da san sang (SERVER_STARTED hoac lan dung dau tien). */
    public static synchronized TruynaManager manager() {
        if (manager == null) {
            manager = new TruynaManager(
                    RankQuestAPI.database(),
                    RankQuestAPI.economy(),
                    TruynaConfig.get(),
                    name -> {
                        try {
                            return RankQuestAPI.permissions().isBot(name);
                        } catch (RuntimeException e) {
                            return false;
                        }
                    },
                    name -> {
                        try {
                            return RankQuestAPI.permissions().isAdmin(name);
                        } catch (RuntimeException e) {
                            return false;
                        }
                    });
        }
        return manager;
    }

    @Override
    public void onInitialize() {
        TruynaCommands.register();
        TruynaEvents.register();

            com.rankquest.config.ConfigResetRegistry.register("truyna", "Truy nã 24h",
                    "/rankquest/truyna.json",
                    () -> net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                            .resolve("rankquest/truyna/truyna.json"),
                    TruynaConfig::reload);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            TruynaConfig config = TruynaConfig.get();
            TruynaManager m = manager();
            m.setConfig(config);

            m.startup(onlineNames(server), result -> {
                TruynaState state = m.current();
                if (result != null && result.kind() == TruynaManager.TickKind.ROLLED && state != null) {
                    announceNewTarget(server, state);
                }
                if (state == null) {
                    LOGGER.info("[RankQuest] module truyna da nap (chua co muc tieu)");
                } else {
                    LOGGER.info("[RankQuest] module truyna da nap (muc tieu: {}, {} Point, {})",
                            displayName(state.target()), state.reward(), state.status());
                }
            });
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            // GUI cap nhat moi giay (chi khi co nguoi mo /truyna)
            if (server.getTickCount() % 20 == 0) {
                TruynaGui.tick();
            }

            if (server.getTickCount() % 20 != 0 || !RankQuestAPI.isReady()) {
                return;
            }
            TruynaManager m = manager();
            m.tickAsync(System.currentTimeMillis(), onlineNames(server), result -> {
                if (result == null || result.kind() == TruynaManager.TickKind.NONE) {
                    return;
                }
                if (result.kind() == TruynaManager.TickKind.EXPIRED && result.previous() != null) {
                    broadcast(server, TruynaConfig.get().messages.prefix + TruynaText.fill(
                            TruynaConfig.get().messages.expired,
                            "target", displayName(result.previous().target())));
                } else if (result.kind() == TruynaManager.TickKind.ROLLED && result.state() != null) {
                    announceNewTarget(server, result.state());
                }
            });
        });
    }

    // ---------------- tien ich dung chung ----------------

    /** Ten hien thi dep nhat: ten that neu dang online, khong thi ten da chuan hoa. */
    public static String displayName(String rawName) {
        String key = NameKey.of(rawName);
        if (key.isEmpty()) {
            return "?";
        }
        try {
            MinecraftServer server = RankQuestAPI.server();
            if (server != null) {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (NameKey.same(player.getScoreboardName(), key)) {
                        return player.getScoreboardName();
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // server chua san sang
        }
        return key;
    }

    public static List<String> onlineNames(MinecraftServer server) {
        List<String> names = new ArrayList<>();
        if (server == null) {
            return names;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            names.add(player.getScoreboardName());
        }
        return names;
    }

    public static void broadcast(MinecraftServer server, String text) {
        if (server == null || text == null) {
            return;
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
    }

    public static void playTo(ServerPlayer player, SoundEvent sound, float volume, float pitch) {
        if (player == null || sound == null) {
            return;
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound,
                SoundSource.MASTER, volume, pitch);
    }

    public static void playGlobal(MinecraftServer server, SoundEvent sound, float volume, float pitch) {
        if (server == null || sound == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            playTo(player, sound, volume, pitch);
        }
    }

    /** Thong bao toan server khi co muc tieu moi. */
    public static void announceNewTarget(MinecraftServer server, TruynaState state) {
        if (state == null) {
            return;
        }
        TruynaConfig.Messages msg = TruynaConfig.get().messages;
        String display = displayName(state.target());
        broadcast(server, msg.prefix + TruynaText.fill(msg.announce,
                "target", display, "reward", String.valueOf(state.reward())));
        broadcast(server, msg.prefix + TruynaText.fill(msg.hint,
                "target", display, "reward", String.valueOf(state.reward()),
                "time", TruynaTime.hms(state.expiresAt() - System.currentTimeMillis())));
        playGlobal(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
    }
}
