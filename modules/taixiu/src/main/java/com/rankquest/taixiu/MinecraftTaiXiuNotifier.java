package com.rankquest.taixiu;

import com.rankquest.permission.PermissionManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.Objects;
import java.util.function.Supplier;

public final class MinecraftTaiXiuNotifier implements TaiXiuNotifier {

    private final Supplier<MinecraftServer> serverSupplier;
    private final PermissionManager permissions;
    private ServerBossEvent bossbar;
    private long bossbarSessionId = -1;

    public MinecraftTaiXiuNotifier(Supplier<MinecraftServer> serverSupplier,
                                   PermissionManager permissions) {
        this.serverSupplier = Objects.requireNonNull(serverSupplier);
        this.permissions = Objects.requireNonNull(permissions);
    }

    @Override
    public void broadcast(String message) {
        execute(server -> server.getPlayerList().broadcastSystemMessage(
                Component.literal(message), false));
    }

    @Override
    public void send(String playerName, String message) {
        execute(server -> {
            ServerPlayer player = server.getPlayerList().getPlayerByName(playerName);
            if (player != null) {
                player.sendSystemMessage(Component.literal(message));
            }
        });
    }

    @Override
    public void adminAlert(String message) {
        execute(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (permissions.isAdminOrConsole(player.getName().getString(), false)) {
                    player.sendSystemMessage(Component.literal(message));
                }
            }
        });
    }

    @Override
    public void updateBossbar(long sessionId, long openedAt, long closesAt) {
        execute(server -> {
            if (bossbar == null || bossbarSessionId != sessionId) {
                clearBossbar(server);
                bossbar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.YELLOW,
                        BossEvent.BossBarOverlay.PROGRESS);
                bossbarSessionId = sessionId;
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                bossbar.addPlayer(player);
            }
            long now = System.currentTimeMillis();
            long duration = Math.max(1, closesAt - openedAt);
            long remaining = Math.max(0, closesAt - now);
            bossbar.setProgress((float) Math.min(1.0, (double) remaining / duration));
            bossbar.setName(Component.literal("§6Tài Xỉu #" + sessionId + " §7- còn "
                    + Math.max(0, remaining / 1_000) + " giây"));
            bossbar.setVisible(true);
        });
    }

    @Override
    public void clearBossbar() {
        execute(this::clearBossbar);
    }

    private void execute(java.util.function.Consumer<MinecraftServer> action) {
        MinecraftServer server = serverSupplier.get();
        if (server != null) {
            server.execute(() -> action.accept(server));
        }
    }

    private void clearBossbar(MinecraftServer server) {
        if (bossbar != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                bossbar.removePlayer(player);
            }
            bossbar = null;
            bossbarSessionId = -1;
        }
    }
}
