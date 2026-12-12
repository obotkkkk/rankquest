package com.rankquest.truyna;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.Suggest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** /truyna (GUI) va /rq truyna reroll|random|set|clear|reload|status. */
public final class TruynaCommands {

    private TruynaCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("truyna")
                .executes(ctx -> openGui(ctx.getSource()))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))));

        CommandRegistry.addRqGroup("truyna", group -> group
                .then(Commands.literal("reroll").executes(ctx -> reroll(ctx.getSource())))
                .then(Commands.literal("random").executes(ctx -> reroll(ctx.getSource())))
                .then(Commands.literal("set")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(Suggest.players())
                                .executes(ctx -> setTarget(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"), 0))
                                .then(Commands.argument("point", IntegerArgumentType.integer(1))
                                        .executes(ctx -> setTarget(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                IntegerArgumentType.getInteger(ctx, "point"))))))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource()))));
    }

    // ---------------- GUI ----------------

    private static int openGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            return status(source);
        }
        TruynaGui.open(player);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        TruynaManager manager = TruyNaModule.manager();
        TruynaState state = manager.current();
        long now = System.currentTimeMillis();
        TruynaConfig cfg = TruynaConfig.get();

        Message.line(source, "§c§l✦ TRUY NÃ ✦");
        if (state == null) {
            Message.line(source, cfg.messages.no_target);
            return 1;
        }
        switch (state.status()) {
            case ACTIVE -> {
                Message.line(source, "§7Mục tiêu: §f" + TruyNaModule.displayName(state.target()));
                Message.line(source, "§7Tiền thưởng: §e" + state.reward() + " Point");
                Message.line(source, "§7Còn lại: §a" + TruynaTime.hms(state.remainingMs(now)));
            }
            case CLAIMED -> {
                Message.line(source, "§aMục tiêu §f" + TruyNaModule.displayName(state.target())
                        + " §ađã bị hạ gục bởi §f" + state.claimedBy() + "§a.");
                Message.line(source, "§7Mục tiêu mới sau: §a" + TruynaTime.hms(manager.remainingMs(now)));
            }
            default -> {
                Message.line(source, "§7Phiên của §f" + TruyNaModule.displayName(state.target())
                        + " §7đã kết thúc.");
                Message.line(source, "§7Mục tiêu mới sau: §a" + TruynaTime.hms(manager.remainingMs(now)));
            }
        }
        return 1;
    }

    // ---------------- admin ----------------

    private static int reroll(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TruynaManager manager = TruyNaModule.manager();
        String actor = actor(source);
        manager.rerollAsync(actor, TruyNaModule.onlineNames(source.getServer()), state -> {
            if (state == null) {
                Message.line(source, TruynaConfig.get().messages.no_candidates);
                return;
            }
            TruyNaModule.announceNewTarget(source.getServer(), state);
            Message.line(source, "§a✔ Đã chọn mục tiêu mới: §f"
                    + TruyNaModule.displayName(state.target()) + " §7- thưởng §e"
                    + state.reward() + " Point§7. Hết hạn sau §a"
                    + TruynaTime.hms(state.expiresAt() - System.currentTimeMillis()) + "§7.");
        });
        return 1;
    }

    private static int setTarget(CommandSourceStack source, String targetName, int reward) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(targetName);
        if (target.isEmpty()) {
            Message.line(source, "§cTên người chơi không hợp lệ.");
            return 0;
        }
        if (isBot(target)) {
            Message.line(source, "§cKhông thể chọn bot làm mục tiêu truy nã.");
            return 0;
        }
        TruynaManager manager = TruyNaModule.manager();
        manager.setTargetAsync(target, reward, actor(source), state -> {
            if (state == null) {
                Message.line(source, "§cKhông đặt được mục tiêu truy nã.");
                return;
            }
            TruyNaModule.announceNewTarget(source.getServer(), state);
            Message.line(source, "§a✔ Đã chỉ định mục tiêu: §f" + TruyNaModule.displayName(state.target())
                    + " §7- thưởng §e" + state.reward() + " Point§7. Hết hạn sau §a"
                    + TruynaTime.hms(state.expiresAt() - System.currentTimeMillis()) + "§7.");
        });
        return 1;
    }

    private static int clear(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TruyNaModule.manager().clearAsync(actor(source), cleared -> {
            if (cleared) {
                Message.line(source, "§a✔ Đã huỷ phiên truy nã hiện tại.");
            } else {
                Message.line(source, "§7Hiện không có phiên truy nã nào đang mở.");
            }
        });
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TruynaConfig.reload();
        TruynaConfig cfg = TruynaConfig.get();
        TruyNaModule.manager().setConfig(cfg);
        Message.line(source, "§a✔ Đã tải lại truyna.json — thưởng §e" + cfg.minReward()
                + "-" + cfg.maxReward() + " Point§7, chế độ §e" + (cfg.fixedMode()
                ? "cố định " + String.format("%02d:%02d", cfg.reset_hour, cfg.reset_minute)
                : "24 giờ kể từ lúc chọn") + "§7, loại admin: §e" + cfg.exclude_admins);
        return 1;
    }

    // ---------------- helper ----------------

    private static boolean isAdmin(CommandSourceStack source) {
        try {
            return RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(),
                    source.getEntity() == null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isBot(String name) {
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String actor(CommandSourceStack source) {
        return source.getEntity() == null ? "console" : source.getTextName();
    }
}
