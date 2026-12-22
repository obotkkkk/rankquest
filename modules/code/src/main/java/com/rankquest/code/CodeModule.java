package com.rankquest.code;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-code: code quà tặng.
 *
 * <ul>
 *   <li>{@code /rq code add <mã> [sốNgười]} — admin mở GUI set đồ + Point + số người nhận.</li>
 *   <li>{@code /rq code del <mã>} — xoá (hoàn phần chưa nhận cho admin).</li>
 *   <li>{@code /rq code list} — danh sách mã.</li>
 *   <li>{@code /code <mã>} — người chơi nhận (mỗi người mỗi mã 1 lần).</li>
 * </ul>
 *
 * <p>An toàn: Point từ ví người tạo lúc claim qua EconomyCoreApi (idempotent);
 * item chia đều không nhân bản; mỗi người 1 lần (INSERT OR IGNORE); mã lưu DB.</p>
 */
public final class CodeModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static CodeManager manager;

    public static synchronized CodeManager manager() {
        return manager;
    }

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                var db = RankQuestAPI.database();
                if (db == null || !db.isReady()) {
                    LOGGER.error("[Code] DB chưa sẵn sàng!");
                    return;
                }
                if (manager == null) {
                    manager = new CodeManager(db);
                }
                manager.store().migrate();
                CodeConfig.load();
                com.rankquest.config.ConfigResetRegistry.register("code", "Code quà tặng (thông báo)",
                        "/rankquest/code.json", CodeConfig::configPath, CodeConfig::reload);
                try {
                    RankQuestAPI.modules().register(ModuleDescriptor.builder("rankquest-code", "1.0.0")
                            .requires("rankquest-core").build());
                } catch (RuntimeException ignored) {
                    // đã đăng ký
                }
                LOGGER.info("[Code] sẵn sàng.");
            } catch (Throwable t) {
                LOGGER.error("[Code] bootstrap lỗi: {}", t.toString(), t);
            }
        });

        registerCommands();

        // Nhập số qua chat — CHỈ nuốt khi đang nhập (đã học bài từ bug không chat được!)
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            try {
                if (!(sender instanceof ServerPlayer sp) || manager == null) {
                    return true;
                }
                boolean swallowed = manager.handleChat(sp, message.signedContent());
                if (swallowed) {
                    LOGGER.info("[Code] nuot chat cua {} (dang nhap so code - tu het 30s)",
                            sp.getName().getString());
                }
                return !swallowed; // false CHỈ khi đã nuốt
            } catch (RuntimeException e) {
                LOGGER.warn("[Code] loi chat input: {}", e.toString());
                return true;
            }
        });

        LOGGER.info("[Code] onInitialize xong.");
    }

    private static void registerCommands() {
        // Người chơi
        CommandRegistry.addPlayer(Commands.literal("code")
                // /code (không đối số): hiện danh sách mã còn nhận được - bấm để nhận
                .executes(ctx -> {
                    if (!(ctx.getSource().getEntity() instanceof ServerPlayer player)) {
                        Message.line(ctx.getSource(), "§cChỉ người chơi dùng được /code.");
                        return 1;
                    }
                    if (manager == null) {
                        Message.line(ctx.getSource(), "§cHệ thống chưa sẵn sàng.");
                        return 1;
                    }
                    manager.listAvailable(player);
                    return 1;
                })
                .then(Commands.argument("mã", StringArgumentType.word())
                        .executes(ctx -> {
                            if (!(ctx.getSource().getEntity() instanceof ServerPlayer player)) {
                                Message.line(ctx.getSource(), "§cChỉ người chơi dùng được /code.");
                                return 1;
                            }
                            if (manager == null) {
                                Message.line(ctx.getSource(), "§cHệ thống chưa sẵn sàng.");
                                return 1;
                            }
                            manager.claim(player, StringArgumentType.getString(ctx, "mã"));
                            return 1;
                        })));

        // Admin
        CommandRegistry.addRqGroup("code", group -> group
                .then(Commands.literal("add")
                        .then(Commands.argument("mã", StringArgumentType.word())
                                .executes(ctx -> add(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "mã"), 1))
                                .then(Commands.argument("soNguoi", IntegerArgumentType.integer(0, 10000))
                                        .executes(ctx -> add(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "mã"),
                                                IntegerArgumentType.getInteger(ctx, "soNguoi"))))))
                .then(Commands.literal("del")
                        .then(Commands.argument("mã", StringArgumentType.word())
                                .executes(ctx -> del(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "mã")))))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!admin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    CodeConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại code.json");
                    return 1;
                })));
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static int add(CommandSourceStack source, String code, int maxClaims) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi mở được GUI tạo code.");
            return 1;
        }
        if (manager == null) {
            Message.line(source, "§cHệ thống chưa sẵn sàng.");
            return 1;
        }
        String normalized = CodeManager.normalize(code);
        if (normalized == null) {
            Message.line(source, "§cMã chỉ gồm a-z 0-9 _ - (2-24 ký tự).");
            return 1;
        }
        manager.setCurrentCode(player.getUUID(), normalized);
        CodeGui.setDraft(player.getUUID(), 0, maxClaims);
        CodeGui.openMain(player, normalized);
        return 1;
    }

    private static int del(CommandSourceStack source, String code) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi dùng được (để hoàn đồ chưa nhận cho bạn).");
            return 1;
        }
        if (manager == null) {
            return 1;
        }
        String err = manager.deleteCode(code, player);
        if (err != null) {
            Message.line(source, "§c" + err);
        } else {
            Message.line(source, "§a✔ Đã xoá mã §f" + code
                    + "§a (phần đồ chưa nhận đã hoàn lại túi bạn).");
        }
        return 1;
    }

    private static int list(CommandSourceStack source) {
        if (!admin(source)) {
            return Message.noPermission(source);
        }
        if (manager == null) {
            return 1;
        }
        try {
            var rewards = manager.store().listAll();
            Message.line(source, "§6§l✦ DANH SÁCH CODE ✦ (" + rewards.size() + ")");
            for (var r : rewards) {
                int claims = manager.store().countClaimsOf(r.code());
                String max = r.maxClaims() == 0 ? "∞" : Integer.toString(r.maxClaims());
                Message.line(source, "§e" + r.code() + " §7- " + claims + "/" + max
                        + " lượt §7| " + (r.point() > 0 ? "§e" + r.point() + " Point " : "")
                        + (r.itemsSnbt() != null && !r.itemsSnbt().isBlank() ? "§f+đồ" : "")
                        + " §8(bởi " + r.creator() + ")");
            }
        } catch (Exception e) {
            Message.line(source, "§cLỗi DB: " + e);
        }
        return 1;
    }
}
