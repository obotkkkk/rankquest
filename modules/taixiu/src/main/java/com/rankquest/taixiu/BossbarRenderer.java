package com.rankquest.taixiu;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Ve thanh dem nguoc tren server thread. Chi MOT ServerBossEvent cho phien hien tai,
 * chi gui goi khi CountdownRenderer tra ve frame moi.
 */
public final class BossbarRenderer {

    private final DisplayBus displays;
    private final CountdownRenderer renderer;
    private final Set<UUID> shown = new HashSet<>();
    private ServerBossEvent bossbar;
    private long sessionId = -1L;

    public BossbarRenderer(DisplayBus displays) {
        this(displays, new CountdownRenderer());
    }

    public BossbarRenderer(DisplayBus displays, CountdownRenderer renderer) {
        this.displays = Objects.requireNonNull(displays);
        this.renderer = Objects.requireNonNull(renderer);
    }

    /** Goi moi tick tren server thread. */
    public void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        CountdownRenderer.Frame frame = renderer.poll(displays.current());
        if (frame == null) {
            return;
        }
        if (!frame.visible()) {
            removeBossbar();
            return;
        }
        if (bossbar == null || sessionId != frame.sessionId()) {
            removeBossbar();
            bossbar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.YELLOW,
                    BossEvent.BossBarOverlay.PROGRESS);
            sessionId = frame.sessionId();
        }
        bossbar.setName(Component.literal(frame.text()));
        bossbar.setProgress(frame.progress());
        bossbar.setVisible(true);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            add(player);
        }
    }

    public void onJoin(ServerPlayer player) {
        if (bossbar != null) {
            add(player);
        }
    }

    public void onLeave(ServerPlayer player) {
        if (bossbar != null && shown.remove(player.getUUID())) {
            bossbar.removePlayer(player);
        }
    }

    /** Tat module / tat server: bo thanh va quen trang thai da ve. */
    public void clear() {
        renderer.reset();
        removeBossbar();
    }

    private void add(ServerPlayer player) {
        if (shown.add(player.getUUID())) {
            bossbar.addPlayer(player);
        }
    }

    private void removeBossbar() {
        if (bossbar != null) {
            bossbar.removeAllPlayers();
            bossbar = null;
        }
        shown.clear();
        sessionId = -1L;
    }
}
