package com.rankquest.thachdau.mc;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.thachdau.DuelEngine;
import com.rankquest.thachdau.DuelInvite;
import com.rankquest.thachdau.DuelMessages;
import com.rankquest.thachdau.DuelRow;
import com.rankquest.thachdau.DuelTime;
import com.rankquest.thachdau.PlayerSnapshot;
import com.rankquest.thachdau.ThachDauConfig;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

import java.util.Map;

/** Lenh /thachdau (nguoi choi) va /rq thachdau (quan tri). */
public final class ThachDauCommands {

    private ThachDauCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("thachdau")
                .executes(context -> help(context.getSource()))
                .then(Commands.literal("chapnhan").executes(context -> accept(context.getSource())))
                .then(Commands.literal("tuchoi").executes(context -> reject(context.getSource())))
                .then(Commands.literal("huy").executes(context -> cancelOwn(context.getSource())))
                .then(Commands.literal("info").executes(context -> info(context.getSource())))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(suggestTargets())
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> request(context.getSource(),
                                        StringArgumentType.getString(context, "player"),
                                        LongArgumentType.getLong(context, "amount"))))));

        CommandRegistry.addRqGroup("thachdau", group -> group
                .then(Commands.literal("bat").executes(context -> setState(context.getSource(), true)))
                .then(Commands.literal("tat").executes(context -> setState(context.getSource(), false)))
                .then(Commands.literal("huy")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(suggestTargets())
                                .executes(context -> adminCancel(context.getSource(),
                                        StringArgumentType.getString(context, "player")))))
                .then(Commands.literal("trangthai").executes(context -> adminInfo(context.getSource())))
                .then(Commands.literal("reload").executes(context -> reload(context.getSource()))));
    }

    // ---------------- lenh nguoi choi ----------------

    private static int help(CommandSourceStack source) {
        String prefix = "§8[§6Thách đấu§8] §7";
        reply(source, prefix + "§e/thachdau <người chơi> <point> §7- gửi lời mời");
        reply(source, prefix + "§e/thachdau chapnhan §7- nhận lời mời đang chờ");
        reply(source, prefix + "§e/thachdau tuchoi §7- từ chối lời mời");
        reply(source, prefix + "§e/thachdau huy §7- rút lời mời đã gửi");
        reply(source, prefix + "§e/thachdau info §7- xem trận đang mở");
        return 1;
    }

    private static int request(CommandSourceStack source, String targetName, long amount) {
        ServerPlayer self = self(source);
        if (self == null) {
            return reply(source, "§cChỉ dùng được trong game.");
        }
        if (amount <= 0) {
            return reply(source, ThachDauModule.config().messages.errorAmount);
        }
        MinecraftServer server = source.getServer();
        ServerPlayer target = DuelBars.findPlayer(server, targetName);
        PlayerSnapshot mine = snapshot(self);
        PlayerSnapshot other = target == null
                ? PlayerSnapshot.offline(targetName) : snapshot(target);
        RankQuestAPI.database().async("thachdau.request",
                () -> ThachDauModule.engine().request(mine, other, amount));
        return 1;
    }

    private static int accept(CommandSourceStack source) {
        ServerPlayer self = self(source);
        if (self == null) {
            return reply(source, "§cChỉ dùng được trong game.");
        }
        ThachDauConfig.Messages messages = ThachDauModule.config().messages;
        var invite = ThachDauModule.engine().pendingInvite(self.getName().getString());
        if (invite.isEmpty()) {
            return reply(source, messages.errorNoInvite);
        }
        DuelInvite pending = invite.get();
        ServerPlayer challenger = DuelBars.findPlayer(source.getServer(), pending.challenger());
        PlayerSnapshot mine = snapshot(self);
        PlayerSnapshot theirs = challenger == null
                ? PlayerSnapshot.offline(pending.challenger()) : snapshot(challenger);
        RankQuestAPI.database().async("thachdau.accept",
                () -> ThachDauModule.engine().accept(mine, theirs));
        return 1;
    }

    private static int reject(CommandSourceStack source) {
        ServerPlayer self = self(source);
        if (self == null) {
            return reply(source, "§cChỉ dùng được trong game.");
        }
        PlayerSnapshot mine = snapshot(self);
        RankQuestAPI.database().async("thachdau.reject",
                () -> ThachDauModule.engine().reject(mine));
        return 1;
    }

    private static int cancelOwn(CommandSourceStack source) {
        ServerPlayer self = self(source);
        if (self == null) {
            return reply(source, "§cChỉ dùng được trong game.");
        }
        PlayerSnapshot mine = snapshot(self);
        RankQuestAPI.database().async("thachdau.cancel",
                () -> ThachDauModule.engine().cancelOutgoing(mine));
        return 1;
    }

    private static int info(CommandSourceStack source) {
        ServerPlayer self = self(source);
        String name = self == null ? "" : self.getName().getString();
        RankQuestAPI.database().async("thachdau.info", () -> {
            ThachDauConfig cfg = ThachDauModule.config();
            DuelEngine engine = ThachDauModule.engine();
            if (!engine.accepting()) {
                reply(source, cfg.messages.errorModuleClosed);
                return;
            }
            DuelRow row = name.isEmpty() ? null : engine.openDuelOf(name);
            if (row == null) {
                reply(source, cfg.messages.infoNoDuel);
                engine.pendingInvite(name).ifPresentOrElse(
                        invite -> reply(source, DuelMessages.render(cfg.messages.requestLine,
                                Map.of("challenger", invite.challenger(),
                                        "amount", Long.toString(invite.amount())))),
                        () -> {
                        });
                return;
            }
            long left = row.endsAt() == null ? 0L
                    : Math.max(0L, (row.endsAt() - System.currentTimeMillis()) / 1000L);
            long pool = row.totalStake();
            long prize = pool - pool * Math.max(0, Math.min(100, cfg.duel.feePercent)) / 100;
            reply(source, DuelMessages.render(cfg.messages.infoDuel, Map.of(
                    "opponent", row.opponentOf(name),
                    "stake", Long.toString(row.amount()),
                    "prize", Long.toString(prize),
                    "time", DuelTime.format(left))));
        });
        return 1;
    }

    // ---------------- lenh quan tri ----------------

    private static int setState(CommandSourceStack source, boolean on) {
        if (!requireAdmin(source, on ? "bat" : "tat")) {
            return 0;
        }
        String actor = actor(source);
        RankQuestAPI.database().async("thachdau.state", () -> {
            DuelEngine.Result result = ThachDauModule.engine().setOpen(on, actor);
            reply(source, result.ok()
                    ? (on ? "§aĐã bật nhận lời mời thách đấu."
                    : "§cĐã tắt nhận lời mời thách đấu.")
                    : "§cKhông đổi được trạng thái.");
        });
        return 1;
    }

    private static int adminCancel(CommandSourceStack source, String targetName) {
        if (!requireAdmin(source, "huy")) {
            return 0;
        }
        String actor = actor(source);
        RankQuestAPI.database().async("thachdau.admin.cancel", () -> {
            ThachDauConfig.Messages messages = ThachDauModule.config().messages;
            DuelEngine.Result result = ThachDauModule.engine().adminCancel(targetName, actor);
            switch (result.code()) {
                case "ok" -> reply(source, String.format(messages.adminDrawn, result.duelId()));
                case "queued" -> reply(source, String.format(messages.adminQueued, result.duelId()));
                default -> reply(source, messages.adminNotFound);
            }
        });
        return 1;
    }

    private static int adminInfo(CommandSourceStack source) {
        if (!requireAdmin(source, "trangthai")) {
            return 0;
        }
        RankQuestAPI.database().async("thachdau.admin.info", () -> {
            DuelEngine engine = ThachDauModule.engine();
            ThachDauConfig cfg = ThachDauModule.config();
            boolean stateOn = engine.moduleStateOn();
            String state = (engine.isOpen() && stateOn) ? "§aBẬT" : "§cĐÓNG";
            int active = engine.activeViews().size();
            reply(source, String.format(cfg.messages.adminState, state,
                    active + "/" + engine.pendingInviteCount()));
        });
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        if (!requireAdmin(source, "reload")) {
            return 0;
        }
        String actor = actor(source);
        RankQuestAPI.database().async("thachdau.reload", () -> {
            ThachDauModule.reloadConfig();
            RankQuestAPI.database().audit(actor, "thachdau.reload", null, "", "ALLOWED");
            reply(source, ThachDauModule.config().messages.adminReloaded);
        });
        return 1;
    }

    // ---------------- tien ich ----------------

    private static SuggestionProvider<CommandSourceStack> suggestTargets() {
        return (CommandContext<CommandSourceStack> context,
                com.mojang.brigadier.suggestion.SuggestionsBuilder builder) -> {
            ServerPlayer self = self(context.getSource());
            String selfKey = self == null ? "" : NameKey.of(self.getName().getString());
            DuelEngine engine = ThachDauModule.engine();
            if (engine == null) {
                return builder.buildFuture();
            }
            for (ServerPlayer player : context.getSource().getServer().getPlayerList().getPlayers()) {
                String name = player.getName().getString();
                String key = NameKey.of(name);
                boolean bot = RankQuestAPI.permissions().isBot(name);
                boolean allowed = RankQuestAPI.permissions().canParticipate(name);
                if (key.equals(selfKey) || bot || !allowed
                        || engine.isBusy(name) || engine.isPending(name)) {
                    continue;
                }
                builder.suggest(name);
            }
            return builder.buildFuture();
        };
    }

    private static PlayerSnapshot snapshot(ServerPlayer player) {
        String name = player.getName().getString();
        GameType mode = player.gameMode();
        return new PlayerSnapshot(name, true, player.level().isPvpAllowed(),
                mode == GameType.SURVIVAL || mode == GameType.ADVENTURE,
                RankQuestAPI.permissions().canParticipate(name),
                RankQuestAPI.permissions().isBot(name));
    }

    private static ServerPlayer self(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer player ? player : null;
    }

    private static String actor(CommandSourceStack source) {
        return source.getTextName();
    }

    private static boolean requireAdmin(CommandSourceStack source, String action) {
        String actor = actor(source);
        boolean allowed = RankQuestAPI.permissions().isAdminOrConsole(actor,
                source.getEntity() == null);
        RankQuestAPI.database().audit(actor, "thachdau." + action, null, "",
                allowed ? "ALLOWED" : "DENIED");
        if (!allowed) {
            Message.noPermission(source);
        }
        return allowed;
    }

    private static int reply(CommandSourceStack source, String message) {
        MinecraftServer server = ThachDauModule.server();
        if (server == null) {
            source.sendSuccess(() -> Component.literal(message), false);
            return 1;
        }
        server.execute(() -> source.sendSuccess(() -> Component.literal(message), false));
        return 1;
    }
}
