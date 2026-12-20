package com.rankquest.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.config.ConfigResetRegistry;
import com.rankquest.util.Message;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.List;

/**
 * Lệnh quản trị tập trung:
 * <ul>
 *   <li>{@code /rq reset <module>} - xem trước các file sẽ bị reset (KHÔNG reset).</li>
 *   <li>{@code /rq reset <module> confirm} - backup + khôi phục config mặc định trong
 *       JAR + reload module (reload lỗi -> rollback về backup).</li>
 *   <li>{@code /rq reset list} - danh sách module đăng ký reset.</li>
 *   <li>{@code /rq resetall confirm} - reset config TẤT CẢ module đã đăng ký.</li>
 * </ul>
 *
 * <p><b>Reset CHỈ tác động CONFIG</b> - tuyệt đối không đụng database, Point, Pet,
 * quest, vé số, đấu giá, lịch sử giao dịch (SPEC Reset Config).</p>
 */
public final class ResetCommands {

    private ResetCommands() {
    }

    public static void register() {
        // /rq clearchat - TU-CỨU: xoá mọi trạng thái "đang nhập" nuốt chat của chính mình
        // (thẻ đổi tên pet / vé tạo rank / giveaway). Command chạy qua đường riêng nên
        // LUÔN dùng được kể cả khi người chơi đang bị nuốt chat.
        CommandRegistry.addRqGroup("clearchat", group -> group
                .executes(ctx -> {
                    if (!(ctx.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer p)) {
                        Message.line(ctx.getSource(), "§cChỉ người chơi dùng được.");
                        return 1;
                    }
                    java.util.List<String> had = ChatPendingRegistry.clearAll(p.getUUID());
                    if (had.isEmpty()) {
                        Message.line(ctx.getSource(), "§7Bạn không kẹt trạng thái nhập nào ("
                                + ChatPendingRegistry.registeredModules().size() + " module theo dõi)."
                                + " §7Nếu vẫn không chat được: thoát vào lại server.");
                    } else {
                        Message.line(ctx.getSource(), "§a✔ Đã xoá trạng thái nhập của: §f"
                                + String.join(", §f", had)
                                + "§a — chat bình thường lại ngay.");
                    }
                    return 1;
                }));

        CommandRegistry.addRqGroup("reset", group -> group
                .executes(ctx -> list(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.argument("module", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            for (ConfigResetRegistry.Entry entry : ConfigResetRegistry.all()) {
                                builder.suggest(entry.moduleId());
                            }
                            builder.suggest("all");
                            return builder.buildFuture();
                        })
                        .executes(ctx -> preview(ctx.getSource(),
                                StringArgumentType.getString(ctx, "module")))
                        .then(Commands.literal("confirm").executes(ctx -> confirm(ctx.getSource(),
                                StringArgumentType.getString(ctx, "module"))))));

        CommandRegistry.addRqGroup("resetall", group -> group
                .executes(ctx -> previewAll(ctx.getSource()))
                .then(Commands.literal("confirm").executes(ctx -> confirmAll(ctx.getSource()))));
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static int list(CommandSourceStack source) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        Message.line(source, "§6§l✦ RESET CONFIG ✦ §7(Chỉ config - KHÔNG đụng dữ liệu người chơi)");
        List<ConfigResetRegistry.Entry> entries = ConfigResetRegistry.all();
        if (entries.isEmpty()) {
            Message.line(source, "§7Chưa có module nào đăng ký reset.");
            return 1;
        }
        for (ConfigResetRegistry.Entry entry : entries) {
            Message.line(source, "§e- " + entry.moduleId() + " §7" + entry.description()
                    + " §8(" + entry.resourcePath() + ")");
        }
        Message.line(source, "§7Dùng: §f/rq reset <module> confirm §7- hoặc §f/rq resetall confirm");
        return 1;
    }

    private static int preview(CommandSourceStack source, String module) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if ("all".equalsIgnoreCase(module)) {
            return previewAll(source);
        }
        ConfigResetRegistry.Entry entry = ConfigResetRegistry.get(module);
        if (entry == null) {
            Message.line(source, "§cKhông có module '" + module + "'. Dùng §f/rq reset list§c.");
            return 1;
        }
        Message.line(source, "§eSẽ reset config của §f" + entry.moduleId()
                + " §evề mặc định trong JAR: §7" + entry.resourcePath());
        Message.line(source, "§7File hiện tại sẽ được §fBACKUP§7 trước; reload lỗi sẽ tự rollback.");
        Message.line(source, "§7Dữ liệu người chơi (Point/Pet/Quest/...) §aKHÔNG BỊ ĐỘNG§7.");
        Message.line(source, "§7Chắc chắn? Chạy: §f/rq reset " + entry.moduleId() + " confirm");
        return 1;
    }

    private static int confirm(CommandSourceStack source, String module) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if ("all".equalsIgnoreCase(module)) {
            return confirmAll(source);
        }
        ConfigResetRegistry.ResetResult result = ConfigResetRegistry.reset(module,
                source.getTextName());
        Message.line(source, (result.ok() ? "§a✔ " : "§c✖ ") + result.message());
        return result.ok() ? 1 : 0;
    }

    private static int previewAll(CommandSourceStack source) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        Message.line(source, "§eSẽ reset config của §f" + ConfigResetRegistry.all().size()
                + " §emodule về mặc định (có backup từng file).");
        Message.line(source, "§7Dữ liệu người chơi §aKHÔNG BỊ ĐỘNG§7. Chắc chắn? Chạy: §f/rq resetall confirm");
        return 1;
    }

    private static int confirmAll(CommandSourceStack source) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        List<ConfigResetRegistry.ResetResult> results = ConfigResetRegistry.resetAll(
                source.getTextName());
        int ok = 0;
        for (ConfigResetRegistry.ResetResult result : results) {
            Message.line(source, (result.ok() ? "§a✔ " : "§c✖ ") + result.message());
            if (result.ok()) {
                ok++;
            }
        }
        Message.line(source, "§6Hoàn tất: §a" + ok + "§6/§f" + results.size()
                + "§6 module reset thành công. Database/dữ liệu người chơi giữ nguyên.");
        return 1;
    }
}
