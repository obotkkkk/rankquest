package com.rankquest.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.util.Message;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /rq help} - help TỔNG: danh sách module ĐANG BẬT (nhóm lệnh đã đăng ký),
 * mô tả ngắn, cách mở help riêng ({@code /rq <module> help} hoặc {@code /<module> help}).
 *
 * <p>Chỉ hiển thị module đã đăng ký nhóm lệnh (module bị tắt/không cài sẽ không có
 * trong danh sách) - không giới thiệu command chưa tồn tại. Phân trang 8 module/trang.</p>
 */
public final class RqHelpCommands {

    private RqHelpCommands() {
    }

    /** Mô tả ngắn từng nhóm lệnh (module nào chưa đăng ký sẽ không hiện). */
    private static final Map<String, String> DESCRIPTIONS = buildDescriptions();

    private static Map<String, String> buildDescriptions() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("quest", "Nhiệm vụ hằng ngày/tuần - /quest");
        m.put("rank", "Rank + prefix chat/tab - /rank");
        m.put("economyshop", "Shop mua/bán vật phẩm - /itemshop, /sellgui");
        m.put("gachapet", "Gacha Pet + nuôi pet - /gacha, /pet");
        m.put("auctionhouse", "Đấu giá - /ah");
        m.put("top", "Bảng xếp hạng - /top");
        m.put("truyna", "Truy nã 24h - /truyna");
        m.put("taixiu", "Tài Xỉu - /taixiu");
        m.put("thachdau", "Thách đấu - /thachdau");
        m.put("veso", "Vé số - /veso");
        m.put("giveaway", "Giveaway (admin dựng thưởng, người chơi /giveaway join)");
        m.put("bothi", "Bố thí Point - /bothi <player> <point>");
        m.put("antrom", "Ăn trộm Point người gần nhất - /antrom");
        m.put("anxin", "Ăn xin Point - /anxin");
        m.put("admin", "Lệnh quản trị - /rq admin ...");
        m.put("reset", "Reset config module - /rq reset <module>");
        m.put("resetall", "Reset config tất cả module - /rq resetall");
        return m;
    }

    /** Help riêng theo nhóm (nếu module có help riêng thì nhóm này dẫn tới đó). */
    private static final Map<String, String> HELP_PATH = buildHelpPaths();

    private static Map<String, String> buildHelpPaths() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("quest", "/quest help");
        m.put("rank", "/rank help");
        m.put("economyshop", "/itemshop help");
        m.put("gachapet", "/rq gachapet help");
        m.put("auctionhouse", "/ah help");
        m.put("taixiu", "/taixiu help");
        m.put("thachdau", "/thachdau help");
        m.put("veso", "/veso help");
        m.put("truyna", "/truyna status");
        m.put("vipshop", "/vipshop help");
        m.put("bothi", "/bothi help");
        m.put("antrom", "/antrom help");
        m.put("anxin", "/anxin help");
        return m;
    }

    public static void register() {
        CommandRegistry.addRqGroup("help", group -> group
                .executes(ctx -> help(ctx.getSource(), 0))
                .then(Commands.argument("page", StringArgumentType.word())
                        .executes(ctx -> {
                            String arg = StringArgumentType.getString(ctx, "page");
                            try {
                                return help(ctx.getSource(), Integer.parseInt(arg) - 1);
                            } catch (NumberFormatException e) {
                                // /rq help <module> -> dẫn tới help riêng của module đó
                                String path = HELP_PATH.get(arg.toLowerCase(java.util.Locale.ROOT));
                                if (path != null) {
                                    Message.line(ctx.getSource(), "§7Help riêng: §f" + path);
                                } else {
                                    Message.line(ctx.getSource(), "§cKhông rõ: '" + arg
                                            + "'. Dùng số trang hoặc tên module.");
                                }
                                return 1;
                            }
                        })));
    }

    private static int help(CommandSourceStack source, int page) {
        var names = CommandRegistry.groupNames();
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String name : names) {
            if (name.equals("help")) {
                continue;
            }
            String desc = DESCRIPTIONS.getOrDefault(name, "Module " + name);
            String helpPath = HELP_PATH.get(name);
            lines.add("§e" + name + " §7- " + desc
                    + (helpPath == null ? "" : " §8(" + helpPath + ")"));
        }
        if (lines.isEmpty()) {
            Message.line(source, "§7Chưa có module nào đăng ký lệnh.");
            return 1;
        }
        int perPage = 8;
        int maxPage = (lines.size() - 1) / perPage;
        int safe = Math.max(0, Math.min(page, maxPage));
        Message.line(source, "§6§l✦ RANKQUEST - HELP ✦ §7(" + lines.size() + " module, trang "
                + (safe + 1) + "/" + (maxPage + 1) + ")");
        for (int i = safe * perPage; i < Math.min(lines.size(), (safe + 1) * perPage); i++) {
            Message.line(source, lines.get(i));
        }
        if (safe < maxPage) {
            Message.line(source, "§7Trang sau: §f/rq help " + (safe + 2));
        }
        Message.line(source, "§7Chi tiết 1 module: §f/rq help <module> §7| Reset config: §f/rq reset list");
        return 1;
    }
}
