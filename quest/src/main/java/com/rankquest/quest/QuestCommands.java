package com.rankquest.quest;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** /quest (GUI), /quest active, /rq quest preview|generate|reset. */
public final class QuestCommands {

    private QuestCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("quest")
                .executes(ctx -> openGui(ctx.getSource()))
                .then(Commands.literal("active").executes(ctx -> activeList(ctx.getSource())))
                .then(Commands.literal("weekly")
                        .executes(ctx -> Message.soon(ctx.getSource(), "/quest weekly", "P8"))
                        .then(Commands.literal("active")
                                .executes(ctx -> Message.soon(ctx.getSource(), "/quest weekly active", "P8")))));

        CommandRegistry.addRqGroup("quest", group -> group
                .then(Commands.literal("preview").executes(ctx -> preview(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("generate").executes(ctx -> generate(ctx.getSource())))
                .then(Commands.literal("reset")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .executes(QuestCommands::reset))));
    }

    private static QuestManager manager() {
        return RankQuestQuest.manager();
    }

    private static int openGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được GUI.");
            return 1;
        }
        manager().expireFor(player.getName().getString());
        QuestGui.openMain(player, 0);
        return 1;
    }

    private static int activeList(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới dùng được lệnh này.");
            return 1;
        }
        String name = player.getName().getString();
        List<QuestManager.PlayerQuest> active = manager().active(name);
        if (active.isEmpty()) {
            Message.line(source, "§7Bạn chưa có nhiệm vụ nào đang làm. Dùng §e/quest§7 để nhận.");
            return 1;
        }
        int maxActive = manager().templates().settings().maxActive()
                + com.rankquest.api.RankQuestAPI.perks(name).questSlots();
        Message.line(source, "§6§lNHIỆM VỤ ĐANG LÀM §7(" + active.size() + "/" + maxActive + ")");
        for (QuestManager.PlayerQuest q : active) {
            Message.line(source, q.template().difficulty().color() + "• §f" + q.template().describe()
                    + " §7- tiến độ §e" + q.progress() + "§7/§e" + q.required()
                    + " §7- thưởng §e" + q.template().reward() + " Point");
        }
        Message.line(source, "§8Tổng nhiệm vụ đã hoàn thành: §f" + manager().completedCount(name));
        return 1;
    }

    private static int preview(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        List<QuestManager.DailyEntry> daily = manager().daily();
        Message.line(source, "§6§lNHIỆM VỤ NGÀY " + QuestManager.today() + " §7(" + daily.size() + " nhiệm vụ)");
        int i = 1;
        for (QuestManager.DailyEntry e : daily) {
            Message.line(source, "§8" + (i++) + ". " + e.template().difficulty().color()
                    + "[" + e.template().difficulty().label() + "] §f" + e.template().describe()
                    + " §7- §e" + e.template().reward() + " Point §8(slot "
                    + (e.slotsTotal() - e.taken()) + "/" + e.slotsTotal() + ")");
        }
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        manager().reloadTemplates();
        var st = manager().templates().settings();
        int perRotation = st.totalPerDifficulty() * Difficulty.values().length;
        Message.line(source, "§aĐã tải lại quests.json: §e" + manager().templates().size()
                + "§a mẫu, §e" + perRotation + "§a nhiệm vụ mỗi lượt, "
                + "§e" + st.rotationHours() + "h/lượt§a, hạn §e" + st.deadlineHours() + "h§a.");
        Message.line(source, "§7Áp dụng ngay: §e/rq quest generate");
        RankQuestAPI.database().audit(source.getTextName(), "quest.reload", null,
                perRotation + "/" + st.rotationHours() + "h", "OK");
        return 1;
    }

    private static int generate(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        manager().regenerateToday();
        RankQuestAPI.database().audit(source.getTextName(), "quest.generate", null, QuestManager.today(), "OK");
        var st = manager().templates().settings();
        int perRotation = st.totalPerDifficulty() * Difficulty.values().length;
        Message.line(source, "§aĐã tạo lại " + perRotation + " nhiệm vụ cho hôm nay.");
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        manager().resetPlayer(target);
        RankQuestAPI.database().audit(source.getTextName(), "quest.reset", target, null, "OK");
        Message.line(source, "§aĐã xoá tiến độ nhiệm vụ của §e" + target + "§a.");
        return 1;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        if (RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return true;
        }
        RankQuestAPI.database().audit(source.getTextName(), "denied", null, null, "DENIED");
        return false;
    }
}
