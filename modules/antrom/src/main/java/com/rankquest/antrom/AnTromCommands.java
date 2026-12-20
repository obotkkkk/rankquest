package com.rankquest.antrom;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/**
 * Lệnh ăn trộm:
 * <ul>
 *   <li>{@code /antrom} - móc Point người chơi gần nhất (xác suất + cooldown).</li>
 *   <li>{@code /antrom help} - hướng dẫn.</li>
 *   <li>{@code /rq antrom reload} - nạp lại config (admin).</li>
 * </ul>
 */
public final class AnTromCommands {

    private static final AnTromLogic LOGIC = new AnTromLogic();

    private AnTromCommands() {
    }

    public static void register() {
        // /antrom + 2 alias vui: /anchom, /2ngon (cùng hành vi - không tạo hệ thống riêng)
        CommandRegistry.addPlayer(Commands.literal("antrom")
                .executes(ctx -> steal(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));
        CommandRegistry.addPlayer(Commands.literal("anchom")
                .executes(ctx -> steal(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));
        CommandRegistry.addPlayer(Commands.literal("2ngon")
                .executes(ctx -> steal(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));

        CommandRegistry.addRqGroup("antrom", group -> group
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!admin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    AnTromConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại antrom.json");
                    return 1;
                })));
    }

    private static int help(CommandSourceStack source) {
        AnTromConfig cfg = AnTromConfig.get();
        Message.line(source, "§c§l✦ ĂN TRỘM ✦");
        Message.line(source, "§e/antrom §7- móc Point từ người chơi GẦN NHẤT");
        Message.line(source, "§7Điều kiện: cùng dimension, cách ≤ §e" + trim(cfg.maxDistance)
                + " §7block, người thật đang online");
        Message.line(source, "§7Xác suất thành công: §e" + cfg.successChance + "%"
                + " §7| Móc: §e" + cfg.minSteal + "-" + cfg.maxSteal + " Point");
        Message.line(source, "§7THẤT BẠI: §cbị thông báo TOÀN SERVER! §7( cooldown broadcast " + cfg.failBroadcastCooldownSeconds + "s )");
        Message.line(source, "§7Cooldown: §e" + cfg.cooldownSeconds + "s"
                + " §7| Giới hạn: §e" + cfg.dailyLimit + " §7lần/ngày");
        Message.line(source, "§7Thất bại: không mất gì, không được gì. Không trộm được từ bot.");
        Message.line(source, "§7Lỗi thường gặp: không có ai gần, đang cooldown, hết lượt hôm nay.");
        return 1;
    }

    private static int steal(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer thief)) {
            Message.line(source, "§cChỉ người chơi dùng được /antrom.");
            return 1;
        }
        var check = LOGIC.findTarget(thief);
        if (!check.ok()) {
            Message.line(source, check.error());
            return 1;
        }
        LOGIC.attempt(thief, check.target());
        return 1;
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : Double.toString(v);
    }
}
