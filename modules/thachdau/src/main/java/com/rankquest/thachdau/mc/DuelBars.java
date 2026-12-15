package com.rankquest.thachdau.mc;

import com.rankquest.thachdau.CountdownClock;
import com.rankquest.thachdau.DuelEngine;
import com.rankquest.thachdau.DuelMessages;
import com.rankquest.thachdau.DuelTime;
import com.rankquest.thachdau.ThachDauConfig;
import com.rankquest.util.NameKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Thanh dem nguoc thach dau. CHI chay tren server thread.
 * Dong ho neo nanoTime; chi cap nhat ten bossbar khi so giay hien thi doi.
 */
final class DuelBars {

    private final Supplier<MinecraftServer> serverSupplier;
    private final Supplier<ThachDauConfig> config;
    private final CountdownClock countdown = new CountdownClock(System::nanoTime,
            System::currentTimeMillis);
    private final Map<String, ServerBossEvent> bars = new HashMap<>();
    private final Map<String, Long> shownSeconds = new HashMap<>();
    private final Map<String, Long> anchors = new HashMap<>();
    private final Map<String, Long> anchorEnds = new HashMap<>();
    private final AtomicLong nextAnchor = new AtomicLong(1L);

    DuelBars(Supplier<MinecraftServer> serverSupplier, Supplier<ThachDauConfig> config) {
        this.serverSupplier = serverSupplier;
        this.config = config;
    }

    /** Bat dau (hoac cap nhat) thanh dem nguoc cho mot nguoi choi. */
    void show(String playerName, String opponent, long startsAt, long endsAt) {
        MinecraftServer server = serverSupplier.get();
        if (server == null) {
            return;
        }
        ServerPlayer player = findPlayer(server, playerName);
        if (player == null) {
            return;
        }
        String key = NameKey.of(playerName);
        ServerBossEvent bar = bars.get(key);
        if (bar == null) {
            bar = new ServerBossEvent(Component.literal(""), BossEvent.BossBarColor.RED,
                    BossEvent.BossBarOverlay.PROGRESS);
            bars.put(key, bar);
        }
        bar.addPlayer(player);
        bar.setVisible(true);
        update(bar, key, opponent, startsAt, endsAt);
    }

    void hide(String playerName) {
        String key = NameKey.of(playerName);
        ServerBossEvent bar = bars.remove(key);
        shownSeconds.remove(key);
        forgetAnchor(key);
        if (bar == null) {
            return;
        }
        bar.removeAllPlayers();
        bar.setVisible(false);
    }

    void hideAll() {
        for (String key : List.copyOf(bars.keySet())) {
            hide(key);
        }
        bars.clear();
        shownSeconds.clear();
        anchors.clear();
        anchorEnds.clear();
        countdown.clear();
    }

    /** Goi moi tick tren server thread: dong bo voi danh sach tran dang ACTIVE. */
    void tick(MinecraftServer server, List<DuelEngine.ActiveView> views) {
        Set<String> alive = new HashSet<>();
        for (DuelEngine.ActiveView view : views) {
            for (String name : new String[]{view.challenger(), view.challenged()}) {
                String key = NameKey.of(name);
                if (findPlayer(server, name) == null) {
                    continue;
                }
                alive.add(key);
                ServerBossEvent bar = bars.get(key);
                if (bar == null) {
                    continue;
                }
                String opponent = NameKey.same(name, view.challenger())
                        ? view.challenged() : view.challenger();
                long anchor = anchorOf(key, view.endsAt());
                long seconds = countdown.secondsLeft(anchor);
                Long last = shownSeconds.get(key);
                if (last == null || last.longValue() != seconds) {
                    shownSeconds.put(key, seconds);
                    bar.setName(barText(opponent, seconds));
                    bar.setProgress(progress(view, seconds));
                }
            }
        }
        Iterator<Map.Entry<String, ServerBossEvent>> iterator = bars.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, ServerBossEvent> entry = iterator.next();
            if (!alive.contains(entry.getKey())) {
                entry.getValue().removeAllPlayers();
                entry.getValue().setVisible(false);
                iterator.remove();
                shownSeconds.remove(entry.getKey());
                forgetAnchor(entry.getKey());
            }
        }
    }

    private void update(ServerBossEvent bar, String key, String opponent,
                        long startsAt, long endsAt) {
        long anchor = anchorOf(key, endsAt);
        long seconds = countdown.secondsLeft(anchor);
        shownSeconds.put(key, seconds);
        bar.setName(barText(opponent, seconds));
        bar.setProgress(progress(startsAt, endsAt, seconds));
    }

    private long anchorOf(String playerKey, long endsAt) {
        Long current = anchors.get(playerKey);
        Long currentEnd = anchorEnds.get(playerKey);
        if (current == null || currentEnd == null || currentEnd != endsAt) {
            long id = nextAnchor.getAndIncrement();
            anchors.put(playerKey, id);
            anchorEnds.put(playerKey, endsAt);
            countdown.anchor(id, endsAt);
            return id;
        }
        return current;
    }

    private void forgetAnchor(String playerKey) {
        Long id = anchors.remove(playerKey);
        anchorEnds.remove(playerKey);
        if (id != null) {
            countdown.forget(id);
        }
    }

    private float progress(DuelEngine.ActiveView view, long seconds) {
        return progress(view.startsAt(), view.endsAt(), seconds);
    }

    private float progress(long startsAt, long endsAt, long seconds) {
        long total = Math.max(1L, endsAt - startsAt);
        long left = seconds * 1000L;
        return Math.max(0f, Math.min(1f, (float) left / (float) total));
    }

    private Component barText(String opponent, long seconds) {
        return Component.literal(DuelMessages.render(config.get().messages.bossbar,
                Map.of("opponent", opponent, "time", DuelTime.format(seconds))));
    }

    static ServerPlayer findPlayer(MinecraftServer server, String name) {
        if (server == null || name == null) {
            return null;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (NameKey.same(player.getName().getString(), name)) {
                return player;
            }
        }
        return null;
    }
}
