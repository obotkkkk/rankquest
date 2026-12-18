package com.rankquest.veso;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.PointAmount;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** /veso (GUI mua ve) va /rq veso reload|reroll|status. */
public final class VesoCommands {

    private VesoCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("veso")
                .executes(ctx -> open(ctx.getSource()))
                .then(Commands.literal("info").executes(ctx -> info(ctx.getSource()))));

        CommandRegistry.addRqGroup("veso", group -> group
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("reroll").executes(ctx -> reroll(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> info(ctx.getSource()))));
    }

    private static int open(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            return info(source);
        }
        if (!RankQuestAPI.isReady()) {
            Message.line(source, "§cHệ thống chưa sẵn sàng, thử lại sau.");
            return 0;
        }
        VesoGui.openPurchase(player);
        return 1;
    }

    private static int info(CommandSourceStack source) {
        if (!RankQuestAPI.isReady()) {
            Message.line(source, "§cHệ thống chưa sẵn sàng, thử lại sau.");
            return 0;
        }
        VesoConfig cfg = VesoConfig.get();
        String name = source.getTextName();
        Message.line(source, "§d§l✦ VÉ SỐ ✦ §7- ngày §f" + VesoTime.today(cfg.zone()));
        Message.line(source, "§7Giá vé: §e" + PointAmount.format(cfg.price())
                + " Point §8| §7hạn mức: §akhông giới hạn");
        Message.line(source, "§7Hết hạn: §c00:00§7 mỗi ngày theo giờ §f" + cfg.timezone);
        VesoModule.manager().todayAsync((day, created) -> {
            if (day == null) {
                Message.line(source, "§cChưa đọc được mục tiêu hôm nay.");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < day.targets().length; i++) {
                if (i > 0) {
                    sb.append("§8, ");
                }
                sb.append("§f").append(VesoItems.displayName(day.targets()[i]));
            }
            Message.line(source, "§7Dãy mục tiêu: " + sb);
            Message.line(source, "§7Thưởng: §e1=" + cfg.rewardFor(1) + "§7, §e3=" + cfg.rewardFor(3)
                    + "§7, §e5=" + cfg.rewardFor(5) + "§7, §e7=" + cfg.rewardFor(7) + " §7Point");
            if (source.getEntity() instanceof ServerPlayer) {
                RankQuestAPI.economy().balanceDecimalAsync(name, balance ->
                        Message.line(source, "§7Số dư của bạn: §e" + PointAmount.format(balance) + " Point"));
            }
        });
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        VesoConfig.reload();
        VesoConfig cfg = VesoConfig.get();
        VesoModule.manager().setConfig(cfg);
        Message.line(source, "§a✔ Đã tải lại veso.json — giá vé §e"
                + PointAmount.format(cfg.price()) + " Point§7, múi giờ §e" + cfg.timezone
                + "§7, thưởng 7/7 §e" + cfg.rewardFor(7) + " Point§7.");
        return 1;
    }

    private static int reroll(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        VesoModule.manager().rerollAsync(day -> {
            if (day == null) {
                Message.line(source, "§cKhông tạo lại được dãy mục tiêu.");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < day.targets().length; i++) {
                if (i > 0) {
                    sb.append("§8, ");
                }
                sb.append("§f").append(VesoItems.displayName(day.targets()[i]));
            }
            Message.line(source, "§a✔ Dãy mục tiêu ngày §f" + day.day() + "§a: " + sb);
            RankQuestAPI.database().audit(source.getTextName(), "veso.reroll",
                    "day:" + day.day(), VesoMath.join(day.targets()), "OK");
        });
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
}
