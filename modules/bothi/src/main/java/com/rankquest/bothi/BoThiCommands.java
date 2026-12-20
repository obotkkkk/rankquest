package com.rankquest.bothi;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import com.rankquest.util.Suggest;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/**
 * Lệnh bố thí:
 * <ul>
 *   <li>{@code /bothi <player> <point>} - chuyển Point (ví dụ: /bothi Steve 5000, 5k).</li>
 *   <li>{@code /bothi help} - hướng dẫn.</li>
 *   <li>{@code /rq bothi reload} - nạp lại config (admin).</li>
 * </ul>
 */
public final class BoThiCommands {

    private BoThiCommands() {
    }

    private static final BoThiLogic LOGIC = new BoThiLogic();

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("bothi")
                .executes(ctx -> help(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(Suggest.players())
                        .executes(ctx -> missingAmount(ctx.getSource(),
                                StringArgumentType.getString(ctx, "player")))
                        .then(Commands.argument("point", StringArgumentType.word())
                                .executes(ctx -> donate(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "point"))))));

        CommandRegistry.addRqGroup("bothi", group -> group
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!admin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    BoThiConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại bothi.json");
                    return 1;
                })));
    }

    private static int help(CommandSourceStack source) {
        BoThiConfig cfg = BoThiConfig.get();
        Message.line(source, "§6§l✦ BỐ THÍ ✦");
        Message.line(source, "§e/bothi <player> <point> §7- gửi Point cho người chơi khác");
        Message.line(source, "§7Ví dụ: §f/bothi Steve 5000 §7hoặc §f/bothi Steve 5k");
        Message.line(source, "§7Tối thiểu: §e" + cfg.minPoint + " Point"
                + (cfg.maxPoint > 0 ? " §7- tối đa: §e" + cfg.maxPoint : ""));
        Message.line(source, "§7Giao dịch qua hệ thống Point (có thể trừ thuế chuyển tiền như /pay).");
        if (cfg.broadcastEnabled) {
            Message.line(source, "§7Bố thí ≥ §e" + cfg.broadcastMinPoint
                    + " §7Point sẽ được thông báo toàn server.");
        } else {
            Message.line(source, "§7Thông báo toàn server: §ctắt");
        }
        Message.line(source, "§7Lỗi thường gặp: số tiền âm/0, không đủ Point, người nhận offline"
                + (cfg.requireOnline ? "" : " (đang cho phép offline)"));
        return 1;
    }

    private static int missingAmount(CommandSourceStack source, String player) {
        Message.line(source, "§cThiếu số Point! Dùng: §f/bothi " + player + " <point>");
        return 1;
    }

    private static int donate(CommandSourceStack source, String playerArg, String amountArg) {
        if (!(source.getEntity() instanceof ServerPlayer sender)) {
            Message.line(source, "§cConsole không dùng được /bothi. Dùng /rq admin give.");
            return 1;
        }
        long amount;
        try {
            // Hỗ trợ hậu tố K/M giống /pay (5k = 5.000, 1.5m = 1.500.000)
            amount = PointAmount.parseFlexible(amountArg).longValueExact();
        } catch (IllegalArgumentException | ArithmeticException e) {
            Message.line(source, BoThiConfig.get().messages.badAmount);
            return 1;
        }
        String target = NameKey.of(playerArg);
        var check = LOGIC.validate(sender.getUUID(), sender.getName().getString(), target, amount);
        if (!check.ok()) {
            Message.line(source, check.error());
            return 1;
        }
        LOGIC.execute(source, sender, target, amount, null);
        return 1;
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }
}
