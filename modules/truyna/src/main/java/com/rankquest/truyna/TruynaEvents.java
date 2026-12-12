package com.rankquest.truyna;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.NameKey;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;

/**
 * Su kien: nguoi choi vao server (thong bao truy na) va bi ha guc (tra thuong).
 */
public final class TruynaEvents {

    private TruynaEvents() {
    }

    public static void register() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) {
                return;
            }
            if (!(source.getEntity() instanceof ServerPlayer killer)) {
                return;
            }
            if (victim == killer) {
                return; // tu sat / chenh menh
            }
            onKill(killer, victim);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                onJoin(handler.getPlayer(), server));
    }

    // ---------------- PvP: ha guc muc tieu ----------------

    private static void onKill(ServerPlayer killer, ServerPlayer victim) {
        if (!RankQuestAPI.isReady()) {
            return;
        }
        String killerName = killer.getScoreboardName();
        try {
            if (!RankQuestAPI.permissions().canParticipate(killerName)) {
                return; // bot / ten khong hop le
            }
        } catch (RuntimeException e) {
            return;
        }

        TruynaManager manager = TruyNaModule.manager();
        TruynaState state = manager.current();
        if (state == null || state.status() != TruynaStatus.ACTIVE) {
            return;
        }
        if (!state.isActive(System.currentTimeMillis())) {
            return;
        }
        if (!NameKey.same(state.target(), victim.getScoreboardName())) {
            return; // nan nhan khong phai muc tieu
        }

        TruynaManager.ClaimResult claim = manager.claimSync(state.sessionId(), killerName);
        if (!claim.claimed()) {
            return; // nguoi khac vua san duoc (chong trao 2 lan)
        }

        MinecraftServer server = killer.level().getServer();
        TruynaConfig.Messages msg = TruynaConfig.get().messages;
        String victimDisplay = victim.getScoreboardName();

        TruyNaModule.broadcast(server, msg.prefix + TruynaText.fill(msg.claimed_broadcast,
                "killer", killerName,
                "victim", victimDisplay,
                "reward", String.valueOf(claim.reward())));
        killer.sendSystemMessage(Component.literal(msg.prefix + TruynaText.fill(msg.claimed_killer,
                "killer", killerName,
                "victim", victimDisplay,
                "reward", String.valueOf(claim.reward()))));
        TruyNaModule.playGlobal(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.0f);
        TruyNaModule.playTo(killer, SoundEvents.PLAYER_LEVELUP, 0.8f, 1.4f);
        TruyNaModule.LOGGER.info("[RankQuest] truyna: {} ha guc {} va nhan {} Point",
                killerName, victimDisplay, claim.reward());
    }

    // ---------------- Vao server ----------------

    private static void onJoin(ServerPlayer player, MinecraftServer server) {
        if (!RankQuestAPI.isReady()) {
            return;
        }
        TruynaManager manager = TruyNaModule.manager();
        TruynaState state = manager.current();
        if (state == null || state.status() != TruynaStatus.ACTIVE
                || !state.isActive(System.currentTimeMillis())) {
            return;
        }
        String name = player.getScoreboardName();
        TruynaConfig.Messages msg = TruynaConfig.get().messages;

        if (NameKey.same(state.target(), name)) {
            // chinh muc tieu vua vao server
            player.sendSystemMessage(Component.literal(msg.prefix + TruynaText.fill(msg.target_warning,
                    "target", TruyNaModule.displayName(state.target()),
                    "reward", String.valueOf(state.reward()))));
            TruyNaModule.playTo(player, SoundEvents.BELL_RESONATE, 0.9f, 0.7f);
            return;
        }

        try {
            if (!RankQuestAPI.permissions().canParticipate(name)) {
                return;
            }
        } catch (RuntimeException e) {
            return;
        }
        player.sendSystemMessage(Component.literal(msg.prefix + TruynaText.fill(msg.join_info,
                "target", TruyNaModule.displayName(state.target()),
                "reward", String.valueOf(state.reward()),
                "time", TruynaTime.hms(state.remainingMs(System.currentTimeMillis())))));
    }
}
