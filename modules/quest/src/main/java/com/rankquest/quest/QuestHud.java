package com.rankquest.quest;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.server.level.ServerBossEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thanh tien do nhien vu (bossbar mau tang dan) + thong bao hoan thanh.
 * Moi nguoi choi co the co toi 3 thanh (3 nhiem vu dang lam).
 */
public final class QuestHud {

    /** Thoi gian hien thanh sau lan cap nhat cuoi (ms). */
    private static final long VISIBLE_MS = 5000L;

    private static final Map<String, Map<String, ServerBossEvent>> BARS = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, Long>> LAST_UPDATE = new ConcurrentHashMap<>();
    private static final Map<String, Map<String, String>> LAST_TITLE = new ConcurrentHashMap<>();

    private QuestHud() {
    }

    /** Cap nhat thanh tien do cua 1 nhiem vu. */
    public static void update(ServerPlayer player, String questId, QuestType type, Difficulty diff,
                              String describe, int progress, int required) {
        if (player == null) {
            return;
        }
        String name = player.getName().getString();
        Map<String, ServerBossEvent> bars = BARS.computeIfAbsent(name, k -> new ConcurrentHashMap<>());

        ServerBossEvent bar = bars.get(questId);
        boolean fresh = false;
        String title = title(diff, describe, progress, required);
        float ratio = required <= 0 ? 0f : Math.min(1f, (float) progress / (float) required);
        Map<String, String> titles = LAST_TITLE.computeIfAbsent(name, k -> new ConcurrentHashMap<>());
        String previousTitle = titles.get(questId);
        long now = System.currentTimeMillis();
        Long previousUpdate = LAST_UPDATE.computeIfAbsent(name, k -> new ConcurrentHashMap<>()).get(questId);
        if (!fresh && previousTitle != null && title.equals(previousTitle)
                && previousUpdate != null && now - previousUpdate < 250L) {
            return;
        }
        if (bar == null) {
            bar = new ServerBossEvent(Component.literal(title),
                    colorOf(diff), BossEvent.BossBarOverlay.PROGRESS);
            bars.put(questId, bar);
            fresh = true;
        } else {
            if (!title.equals(previousTitle)) {
                bar.setName(Component.literal(title));
            }
        }
        bar.setProgress(ratio);
        if (ratio >= 1f) {
            bar.setColor(BossEvent.BossBarColor.GREEN);
        }
        if (fresh) {
            bar.addPlayer(player);
        }
        titles.put(questId, title);
        LAST_UPDATE.computeIfAbsent(name, k -> new ConcurrentHashMap<>())
                .put(questId, System.currentTimeMillis());
    }

    /** Goi moi tick: thanh nao qua 5 giay khong tang tien do thi tat. */
    public static void tick() {
        long now = System.currentTimeMillis();
        LAST_UPDATE.forEach((name, perQuest) -> {
            perQuest.forEach((questId, last) -> {
                if (now - last >= VISIBLE_MS) {
                    remove(name, questId);
                }
            });
        });
    }

    /** Xoa thanh khi xong / huy / het han / thoat. */
    public static void remove(String playerName, String questId) {
        Map<String, ServerBossEvent> bars = BARS.get(playerName);
        if (bars == null) {
            return;
        }
        ServerBossEvent bar = bars.remove(questId);
        if (bar != null) {
            bar.removeAllPlayers();
        }
        if (bars.isEmpty()) {
            BARS.remove(playerName);
        }
        Map<String, Long> times = LAST_UPDATE.get(playerName);
        if (times != null) {
            times.remove(questId);
            if (times.isEmpty()) {
                LAST_UPDATE.remove(playerName);
            }
        }
    }

    public static void removeAll(String playerName) {
        LAST_UPDATE.remove(playerName);
        Map<String, ServerBossEvent> bars = BARS.remove(playerName);
        if (bars == null) {
            return;
        }
        for (ServerBossEvent bar : bars.values()) {
            bar.removeAllPlayers();
        }
    }

    private static String title(Difficulty diff, String describe, int progress, int required) {
        int percent = required <= 0 ? 0 : (int) Math.min(100, progress * 100L / required);
        return diff.color() + describe + " §7- §f" + progress + "§7/§f" + required + " §8(" + percent + "%)";
    }

    private static BossEvent.BossBarColor colorOf(Difficulty diff) {
        return switch (diff) {
            case EASY -> BossEvent.BossBarColor.GREEN;
            case NORMAL -> BossEvent.BossBarColor.YELLOW;
            case HARD -> BossEvent.BossBarColor.RED;
        };
    }
}
