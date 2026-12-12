package com.rankquest.taixiu;

import com.rankquest.permission.PermissionManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class MinecraftTaiXiuNotifier implements TaiXiuNotifier {

    private final Supplier<MinecraftServer> serverSupplier;
    private final PermissionManager permissions;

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
    public void playSound(Sound sound) {
        execute(server -> {
            SoundSpec spec = soundSpec(sound);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                playSound(player, spec);
            }
        });
    }

    @Override
    public void playSoundTo(String playerName, Sound sound) {
        execute(server -> {
            ServerPlayer player = server.getPlayerList().getPlayerByName(playerName);
            if (player != null) {
                playSound(player, soundSpec(sound));
            }
        });
    }

    private void execute(Consumer<MinecraftServer> action) {
        MinecraftServer server = serverSupplier.get();
        if (server != null) {
            server.execute(() -> action.accept(server));
        }
    }

    private static void playSound(ServerPlayer player, SoundSpec sound) {
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                sound.event(), SoundSource.MASTER, sound.volume(), sound.pitch());
    }

    private static SoundSpec soundSpec(Sound sound) {
        return switch (sound) {
            case SESSION_OPENED -> new SoundSpec(
                    SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.15f);
            case BET_ACCEPTED -> new SoundSpec(SoundEvents.BELL_RESONATE, 0.45f, 1.5f);
            case BETTING_LOCKED -> new SoundSpec(SoundEvents.BELL_RESONATE, 0.75f, 0.75f);
            case RESULT -> new SoundSpec(SoundEvents.PLAYER_LEVELUP, 0.7f, 1.0f);
            case SESSION_VOIDED -> new SoundSpec(SoundEvents.BELL_RESONATE, 0.65f, 0.6f);
        };
    }

    private record SoundSpec(SoundEvent event, float volume, float pitch) {
    }
}
