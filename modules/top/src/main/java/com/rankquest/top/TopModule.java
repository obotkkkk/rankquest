package com.rankquest.top;

import com.rankquest.api.Perks;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Module TOP: dem kill (player PC/Bedrock, khong tinh bot) + khoi da dao,
 * cap nhat bang xep hang 1 gio/lan, trao Point + rank moi ngay 00:00 (gio VN).
 */
public final class TopModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final String[] CATEGORIES = {"point", "kill", "mine", "breed", "farm", "fish"};
    /** Mac dinh 1 gio cap nhat 1 lan (doi trong top.json: refreshMinutes). */
    private static long refreshMs() {
        return Math.max(1, TopConfig.get().refreshMinutes) * 60_000L;
    }

    private static TopStats stats;
    private static volatile long lastRefresh;
    private static volatile String lastAwardDay = "";
    private static volatile boolean hooksInstalled;
    /** Top 3 dang hien thi (cache) - category -> danh sach. */
    private static final java.util.Map<String, List<TopStats.Entry>> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    public static TopStats stats() {
        if (stats == null) {
            stats = new TopStats(RankQuestAPI.database());
            refresh();
        }
        return stats;
    }

    public static List<TopStats.Entry> cached(String category) {
        stats();
        return CACHE.getOrDefault(category, List.of());
    }

    @Override
    public void onInitialize() {
        CommandRegistry.addPlayer(Commands.literal("top")
                .executes(ctx -> openGui(ctx.getSource()))
                .then(Commands.literal("point").executes(ctx -> print(ctx.getSource(), "point")))
                .then(Commands.literal("kill").executes(ctx -> print(ctx.getSource(), "kill")))
                .then(Commands.literal("dao").executes(ctx -> print(ctx.getSource(), "mine")))
                .then(Commands.literal("breed").executes(ctx -> print(ctx.getSource(), "breed")))
                .then(Commands.literal("farm").executes(ctx -> print(ctx.getSource(), "farm")))
                .then(Commands.literal("fish").executes(ctx -> print(ctx.getSource(), "fish"))));

        // dem kill: chi tinh khi nan nhan la nguoi choi (PC hoac Bedrock), khong tinh bot
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) {
                return;
            }
            if (!(source.getEntity() instanceof ServerPlayer killer)) {
                return;
            }
            String victimName = victim.getName().getString();
            String killerName = killer.getName().getString();
            if (isBot(victimName) || isBot(killerName) || victim == killer) {
                return;
            }
            stats().addKill(killerName);
        });

        // dem dao block tu nhien + thu hoach nong san
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, entity) -> {
            if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return;
            }
            TopEvents.onBlockBreak(sp, world, pos, state);
        });

        CommandRegistry.addRqGroup("top", group -> group
                .then(Commands.literal("check").executes(ctx -> adminCheck(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> adminReload(ctx.getSource()))));

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            stats();
            refresh();
            LOGGER.info("[RankQuest] module top da nap (cap nhat 1 gio/lan, thuong luc 00:00)");
        });

        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private static int adminCheck(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TopConfig.reload();
        refresh();
        Message.line(source, "§aĐã cập nhật bảng TOP và cấp/thu rank theo bảng hiện tại.");
        for (String category : CATEGORIES) {
            List<TopStats.Entry> top = cached(category);
            Message.line(source, "§6" + categoryLabel(category) + "§7: "
                    + (top.isEmpty() ? "§8chưa ai đủ ngưỡng" : ""));
            for (int i = 0; i < top.size(); i++) {
                Message.line(source, "§e" + (i + 1) + ". §f" + top.get(i).name()
                        + " §8- §e" + TopGui.shortNumber(top.get(i).value()));
            }
        }
        return 1;
    }

    private static int adminReload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TopConfig.reload();
        refresh();
        Message.line(source, "§aĐã tải lại top.json — ngưỡng: point ≥ " + TopConfig.get().minPoint
                + ", kill ≥ " + TopConfig.get().minKill + ", đào ≥ " + TopConfig.get().minMine
                + "; cập nhật mỗi " + TopConfig.get().refreshMinutes + " phút.");
        for (String category : CATEGORIES) {
            for (int pos = 1; pos <= 3; pos++) {
                TopRanks.RankSpec spec = TopRanks.spec(category, pos);
                Message.line(source, "§8• §7" + categoryLabel(category) + " top " + pos + ": "
                        + spec.prefix() + " §8(+" + spec.perks().questSlots() + " slot, +"
                        + spec.perks().cancelPerDay() + " huỷ, +" + spec.perks().rewardBonusPct() + "%)");
            }
        }
        return 1;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        try {
            return RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(),
                    source.getEntity() == null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void tick(MinecraftServer server) {
        // don bo nho dem vi tri block da dat (het han 30 phut) moi phut 1 lan
        if (server.getTickCount() % 1200 == 0) {
            PlacedBlocks.purge();
        }
        long now = System.currentTimeMillis();
        if (server.getTickCount() % 20 == 0 && now - lastRefresh >= refreshMs()) {
            refresh();
        }
        if (server.getTickCount() % 20 == 0) {
            String today = LocalDate.now(ZONE).toString();
            if (!today.equals(lastAwardDay)) {
                lastAwardDay = today;
                awardDaily(today);
            }
        }
    }

    // ---------------- bang xep hang ----------------

    private static void refresh() {
        lastRefresh = System.currentTimeMillis();
        TopStats s = stats == null ? new TopStats(RankQuestAPI.database()) : stats;
        stats = s;
        s.snapshotAsync(snapshot -> {
            for (String category : CATEGORIES) {
                CACHE.put(category, snapshot.tops().getOrDefault(category, List.of()));
            }
            syncRanksFromSnapshot(snapshot.holders(), false);
        });
    }

    /** Dong bo rank top theo bang hien tai (ai vao top 3 la co rank ngay). */
    private static void syncRanks(boolean broadcast) {
        stats().snapshotAsync(snapshot -> {
            syncRanksFromSnapshot(snapshot.holders(), broadcast);
        });
    }

    private static void syncRanksFromSnapshot(Map<String, String> holders, boolean broadcast) {
        var server = RankQuestAPI.server();
        if (!RankQuestAPI.hasTopRankHook()) {
            return;
        }
        for (String category : CATEGORIES) {
            List<TopStats.Entry> top = CACHE.getOrDefault(category, List.of());
            java.util.Set<String> newNames = new java.util.HashSet<>();
            for (TopStats.Entry e : top) {
                newNames.add(NameKey.of(e.name()));
            }
            // ai roi khoi top 3 -> thu rank
            for (int pos = 1; pos <= 3; pos++) {
                String oldHolder = holders.get(category + ":" + pos);
                if (oldHolder != null && !newNames.contains(NameKey.of(oldHolder))) {
                    revokeRank(oldHolder, category);
                    stats().setHolder(category, pos, null);
                }
            }
            // ai dang trong top 3 -> cap rank
            for (int pos = 1; pos <= 3 && pos <= top.size(); pos++) {
                String newHolder = top.get(pos - 1).name();
                String oldHolder = holders.get(category + ":" + pos);
                boolean changed = oldHolder == null || !NameKey.of(oldHolder).equals(NameKey.of(newHolder));
                if (changed) {
                    stats().setHolder(category, pos, newHolder);
                    if (broadcast) {
                        broadcast(server, "§e[TOP] §f" + newHolder + " §7vào §6"
                                + categoryLabel(category) + " §7hạng §e" + pos);
                    }
                }
                grantRank(newHolder, category, pos);
            }
        }
    }

    // ---------------- trao thuong moi ngay ----------------

    private static void awardDaily(String day) {
        if (!RankQuestAPI.hasTopRankHook()) {
            LOGGER.warn("[RankQuest] module rank chua san sang, bo qua trao thuong top {}", day);
            return;
        }
        stats().snapshotAsync(snapshot -> {
            for (String category : CATEGORIES) {
                CACHE.put(category, snapshot.tops().getOrDefault(category, List.of()));
            }
            syncRanksFromSnapshot(snapshot.holders(), true);
            for (String category : CATEGORIES) {
                List<TopStats.Entry> top = snapshot.tops().getOrDefault(category, List.of());
                for (int pos = 1; pos <= 3 && pos <= top.size(); pos++) {
                    String holder = top.get(pos - 1).name();
                    int points = TopConfig.get().pointsFor(pos);
                    if (points <= 0) {
                        continue;
                    }
                    stats().recordAward(day, category, pos, holder, points);
                    awardPoints(holder, points, category + ":" + day + ":" + pos);
                }
            }
        });
    }

    private static void grantRank(String playerName, String category, int pos) {
        TopRanks.RankSpec spec = TopRanks.spec(category, pos);
        if (spec == null) {
            return;
        }
        // bo rank top cung bang o vi tri khac (neu co)
        for (int other = 1; other <= 3; other++) {
            if (other != pos) {
                RankQuestAPI.revokeTopRank(playerName, TopRanks.spec(category, other).id());
            }
        }
        Perks perks = spec.perks();
        String result = RankQuestAPI.grantTopRank(playerName, spec.id(), spec.display(), spec.prefix(), perks);
        if (result != null) {
            LOGGER.info("[RankQuest] rank top {} -> {}", spec.id(), playerName);
        }
    }

    private static void revokeRank(String playerName, String category) {
        for (int pos = 1; pos <= 3; pos++) {
            TopRanks.RankSpec spec = TopRanks.spec(category, pos);
            if (spec != null) {
                RankQuestAPI.revokeTopRank(playerName, spec.id());
            }
        }
    }

    private static void awardPoints(String playerName, int points, String key) {
        RankQuestAPI.economy().addAsync(NameKey.of(playerName), points, "top.daily", key, "server",
                result -> {
                    if (!result.ok()) {
                        LOGGER.error("[RankQuest] loi trao Point top cho {}: {}", playerName, result.error());
                    }
                });
    }

    // ---------------- lenh ----------------

    private static int openGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            print(source, "point");
            print(source, "kill");
            print(source, "mine");
            return 1;
        }
        TopGui.open(player);
        return 1;
    }

    private static int print(CommandSourceStack source, String category) {
        Message.line(source, "§6§lTOP " + categoryLabel(category).toUpperCase() + " §7(top 3)");
        List<TopStats.Entry> top = stats().top(category, 3);
        if (top.isEmpty()) {
            Message.line(source, "§7Chưa có ai.");
            return 1;
        }
        String unit = switch (category) {
            case "point" -> "Point";
            case "kill" -> "mạng";
            case "mine" -> "khối";
            case "breed" -> "con";
            case "farm" -> "nông sản";
            default -> "lần";
        };
        for (int i = 0; i < top.size(); i++) {
            Message.line(source, "§e" + (i + 1) + ". §f" + top.get(i).name()
                    + " §8- §e" + TopGui.shortNumber(top.get(i).value()) + " " + unit);
        }
        return 1;
    }

    private static String categoryLabel(String category) {
        return switch (category) {
            case "kill" -> "KILL";
            case "mine" -> "ĐÀO";
            case "breed" -> "CHĂN NUÔI";
            case "farm" -> "NÔNG DÂN";
            case "fish" -> "CÂU CÁ";
            default -> "POINT";
        };
    }

    private static void broadcast(MinecraftServer server, String text) {
        if (server == null) {
            return;
        }
        server.getPlayerList().broadcastSystemMessage(
                net.minecraft.network.chat.Component.literal(text), false);
    }

    private static boolean equalsName(String a, String b) {
        return b != null && NameKey.of(a).equals(NameKey.of(b));
    }

    private static boolean isBot(String name) {
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
