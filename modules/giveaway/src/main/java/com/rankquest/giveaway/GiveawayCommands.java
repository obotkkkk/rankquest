package com.rankquest.giveaway;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** /giveaway (join|status|help) cho người chơi; /rq giveaway (admin GUI). */
public final class GiveawayCommands {

    private GiveawayCommands() {
    }

    public static void register() {
        // Người chơi
        CommandRegistry.addPlayer(Commands.literal("giveaway")
                .executes(ctx -> status(ctx.getSource()))
                .then(Commands.literal("join").executes(ctx -> join(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));

        // Admin GUI
        CommandRegistry.addRqGroup("giveaway", group -> group
                .executes(ctx -> openAdmin(ctx.getSource()))
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!admin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    GiveawayConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại giveaway.json");
                    return 1;
                })));
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static int openAdmin(CommandSourceStack source) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi mở được GUI giveaway.");
            return 1;
        }
        GiveawayGui.openMain(player);
        return 1;
    }

    private static int join(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            return 1;
        }
        if (!GiveawayModule.manager().join(player)) {
            Message.line(source, GiveawayConfig.get().messages.notActive);
        }
        return 1;
    }

    private static int status(CommandSourceStack source) {
        GiveawayManager mgr = GiveawayModule.manager();
        GiveawayManager.Active a = mgr.active();
        if (a == null || System.currentTimeMillis() >= a.deadlineMs) {
            Message.line(source, GiveawayConfig.get().messages.notActive);
            Message.line(source, "§7Admin tạo giveaway: §f/rq giveaway");
            return 1;
        }
        long remain = Math.max(0, (a.deadlineMs - System.currentTimeMillis()) / 1000);
        Message.line(source, GiveawayConfig.get().messages.status
                .replace("{prize}", GiveawayManager.prizeSummary(a.items, a.point))
                .replace("{time}", Long.toString(remain))
                .replace("{count}", Integer.toString(a.participants.size())));
        // v3.1: hiện DANH SÁCH người đã tham gia
        Message.line(source, "§7Đã tham gia: " + mgr.participantNames());
        Message.line(source, "§7Tham gia: §f/giveaway join");
        return 1;
    }

    private static int help(CommandSourceStack source) {
        Message.line(source, "§6§l✦ GIVEAWAY ✦");
        Message.line(source, "§e/giveaway join §7- tham gia giveaway đang chạy");
        Message.line(source, "§e/giveaway §7- xem trạng thái");
        Message.line(source, "§7Admin: §f/rq giveaway §7- GUI dựng thưởng (đồ + Point + số người + thời gian)");
        Message.line(source, "§7Quy tắc: item chia đều theo đơn vị (không nhân bản); Point chia đều,"
                + " lấy từ ví admin lúc phát; số người = 0 thì TẤT CẢ người tham gia nhận.");
        Message.line(source, "§7Lỗi thường gặp: không có giveaway chạy, đã tham gia rồi, hết giờ.");
        return 1;
    }
}
