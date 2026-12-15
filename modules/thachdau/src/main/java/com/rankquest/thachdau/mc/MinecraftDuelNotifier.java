package com.rankquest.thachdau.mc;

import com.rankquest.permission.PermissionManager;
import com.rankquest.thachdau.DuelInvite;
import com.rankquest.thachdau.DuelMessages;
import com.rankquest.thachdau.DuelNotifier;
import com.rankquest.thachdau.SoundSlot;
import com.rankquest.thachdau.SoundSpec;
import com.rankquest.thachdau.ThachDauConfig;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Adapter thong bao: moi phuong thuc co the duoc goi tu thread DB va se duoc
 * chuyen ve server thread truoc khi cham vao API Minecraft.
 */
final class MinecraftDuelNotifier implements DuelNotifier {

    private final Supplier<MinecraftServer> serverSupplier;
    private final Supplier<ThachDauConfig> config;
    private final PermissionManager permissions;
    private final DuelBars bars;

    MinecraftDuelNotifier(Supplier<MinecraftServer> serverSupplier,
                          Supplier<ThachDauConfig> config,
                          PermissionManager permissions,
                          DuelBars bars) {
        this.serverSupplier = serverSupplier;
        this.config = config;
        this.permissions = permissions;
        this.bars = bars;
    }

    @Override
    public void chat(String player, String text) {
        execute(server -> {
            ServerPlayer target = DuelBars.findPlayer(server, player);
            if (target != null) {
                target.sendSystemMessage(Component.literal(text));
            }
        });
    }

    @Override
    public void chatLines(String player, List<String> lines) {
        for (String line : lines) {
            chat(player, line);
        }
    }

    @Override
    public void invite(DuelInvite invite, String challengerName, String targetName,
                       boolean canAccept, int targetBalance) {
        execute(server -> {
            ServerPlayer target = DuelBars.findPlayer(server, targetName);
            if (target == null) {
                return;
            }
            ThachDauConfig.Messages messages = config.get().messages;
            Map<String, String> vars = Map.of(
                    "challenger", challengerName,
                    "opponent", challengerName,
                    "amount", Long.toString(invite.amount()),
                    "seconds", Long.toString(invite.secondsLeft(System.currentTimeMillis())),
                    "balance", Integer.toString(targetBalance));
            target.sendSystemMessage(Component.literal(DuelMessages.render(messages.requestLine, vars)));
            target.sendSystemMessage(Component.literal(
                    DuelMessages.render(messages.requestExpireLine, vars)));

            MutableComponent accept = Component.literal(
                    canAccept ? messages.acceptButton : messages.acceptButtonDisabled);
            if (canAccept) {
                accept.withStyle(style -> style
                        .withClickEvent(new ClickEvent.RunCommand("/thachdau chapnhan"))
                        .withHoverEvent(new HoverEvent.ShowText(
                                Component.literal(DuelMessages.render(messages.acceptHover, vars)))));
            } else {
                accept.withStyle(style -> style.withHoverEvent(new HoverEvent.ShowText(
                        Component.literal(DuelMessages.render(messages.acceptHoverNoMoney, vars)))));
            }
            MutableComponent reject = Component.literal(messages.rejectButton)
                    .withStyle(style -> style
                            .withClickEvent(new ClickEvent.RunCommand("/thachdau tuchoi"))
                            .withHoverEvent(new HoverEvent.ShowText(
                                    Component.literal(messages.rejectHover))));
            target.sendSystemMessage(Component.literal("")
                    .append(accept)
                    .append(Component.literal("   "))
                    .append(reject));
        });
    }

    @Override
    public void sound(String player, SoundSlot slot) {
        execute(server -> {
            ServerPlayer target = DuelBars.findPlayer(server, player);
            if (target == null) {
                return;
            }
            playSound(target, spec(slot));
        });
    }

    @Override
    public void broadcast(String text) {
        execute(server -> server.getPlayerList()
                .broadcastSystemMessage(Component.literal(text), false));
    }

    @Override
    public void broadcastSound(SoundSlot slot) {
        execute(server -> {
            SoundSpec spec = spec(slot);
            if (spec == null || spec.isOff()) {
                return;
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                playSound(player, spec);
            }
        });
    }

    @Override
    public void startBossbar(String player, String opponent, long endsAt, long startsAt) {
        execute(server -> bars.show(player, opponent, startsAt, endsAt));
    }

    @Override
    public void stopBossbar(String player) {
        execute(server -> bars.hide(player));
    }

    @Override
    public void stopAllBossbars() {
        execute(server -> bars.hideAll());
    }

    @Override
    public void adminAlert(String text) {
        execute(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (permissions.isAdminOrConsole(player.getName().getString(), false)) {
                    player.sendSystemMessage(Component.literal(text));
                }
            }
        });
    }

    private SoundSpec spec(SoundSlot slot) {
        ThachDauConfig.Sounds sounds = config.get().sounds;
        return switch (slot) {
            case REQUEST -> sounds.request;
            case ACCEPTED -> sounds.accepted;
            case REJECTED -> sounds.rejected;
            case WIN -> sounds.win;
            case LOSE -> sounds.lose;
            case DRAW -> sounds.draw;
            case BROADCAST -> sounds.broadcast;
        };
    }

    private static void playSound(ServerPlayer player, SoundSpec spec) {
        if (spec == null || spec.isOff()) {
            return;
        }
        Identifier id = Identifier.tryParse(spec.id.trim());
        if (id == null) {
            return;
        }
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.getValue(id);
        if (event == null) {
            return;
        }
        Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(event);
        player.connection.send(new ClientboundSoundPacket(holder, SoundSource.PLAYERS,
                player.getX(), player.getY(), player.getZ(), spec.volume, spec.pitch,
                player.getRandom().nextLong()));
    }

    private void execute(Consumer<MinecraftServer> action) {
        MinecraftServer server = serverSupplier.get();
        if (server == null) {
            return;
        }
        if (server.isSameThread()) {
            action.accept(server);
        } else {
            server.execute(() -> action.accept(server));
        }
    }
}
