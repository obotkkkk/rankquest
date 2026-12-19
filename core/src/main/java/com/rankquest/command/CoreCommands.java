package com.rankquest.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.economy.EconomyManager;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * Lenh thuoc core:
 * - /huongdan, /me (khung), /balance, /point
 * - /rq admin reload | give | take | set
 * Lenh module khac dang ky qua CommandRegistry.
 */
public final class CoreCommands {

    private static boolean coreNodesRegistered = false;

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("huongdan").executes(ctx -> guide(ctx.getSource())));
        if (coreNodesRegistered) {
            return;
        }
        coreNodesRegistered = true;

        CommandRegistry.addPlayer(Commands.literal("balance").executes(ctx -> showBalance(ctx.getSource())));
        CommandRegistry.addPlayer(Commands.literal("point").executes(ctx -> showBalance(ctx.getSource())));
        CommandRegistry.addPlayer(Commands.literal("me").executes(ctx -> profile(ctx.getSource())));
        CommandRegistry.addPlayer(Commands.literal("pay")
                .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                .executes(CoreCommands::pay))));

        CommandRegistry.addRqGroup("admin", group -> group
                .then(Commands.literal("reload").executes(ctx -> adminReload(ctx.getSource())))
                .then(Commands.literal("perf").executes(ctx -> adminPerf(ctx.getSource())))
                .then(Commands.literal("give")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(ctx -> adminChange(ctx, "give")))))
                .then(Commands.literal("take")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(ctx -> adminChange(ctx, "take")))))
                .then(Commands.literal("set")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("amount", StringArgumentType.word())
                                        .executes(ctx -> adminChange(ctx, "set"))))));
    }

    // ---------------- player ----------------

    private static int guide(CommandSourceStack source) {
        Message.line(source, "§6§lRANKQUEST §7- hướng dẫn nhanh");
        Message.line(source, "§e/me §7- hồ sơ, điểm, rank, thành tựu");
        Message.line(source, "§e/balance §e/point §7- xem điểm Point");
        Message.line(source, "§e/quest §7- nhiệm vụ ngày §8| §e/quest weekly §7- nhiệm vụ tuần");
        Message.line(source, "§e/rank §7- cửa hàng rank + kho rank §8| §e/ticket §7- kho vé");
        Message.line(source, "§e/top §7- bảng xếp hạng §8| §e/top season §7- mùa giải");
        Message.line(source, "§e/gacha §7- vòng quay bằng vé");
        Message.line(source, "§8Quản trị: /rq admin reload | /rq admin give <player> <số> | /rq admin gui");
        return 1;
    }

    private static int showBalance(CommandSourceStack source) {
        if (source.getEntity() == null) {
            Message.line(source, "§cConsole không có ví Point. Dùng: /rq admin give <player> <số>");
            return 1;
        }
        String name = source.getTextName();
        RankQuestAPI.economy().balanceDecimalAsync(name, balance ->
                Message.line(source, "§7Point của bạn: §e" + PointAmount.format(balance) + " §7Point"));
        return 1;
    }

    private static int profile(CommandSourceStack source) {
        if (source.getEntity() == null) {
            Message.line(source, "§cLệnh này chỉ dùng trong game.");
            return 1;
        }
        String name = source.getTextName();
        RankQuestAPI.economy().balanceDecimalAsync(name, balance -> {
            boolean bot = RankQuestAPI.permissions().isBot(name);
            Message.line(source, "§6§lHỒ SƠ §7- " + name + (bot ? " §8[§7BOT§8]" : ""));
            Message.line(source, "§7Point: §e" + PointAmount.format(balance));
            String rankLine = RankQuestAPI.rankLine(name);
            if (bot) {
                Message.line(source, "§7Rank đang dùng: §8[§7BOT§8]");
            } else if (rankLine == null || rankLine.isBlank()) {
                Message.line(source, "§7Rank đang dùng: §8chưa chọn §7- xem §e/rank§7 hoặc §e/khorank");
            } else {
                Message.line(source, "§7Rank đang dùng: " + rankLine);
                var perks = RankQuestAPI.perks(name);
                Message.line(source, "§7Quyền lợi: §e+" + perks.questSlots() + " slot nhiệm vụ§7, §e+"
                        + perks.cancelPerDay() + " lượt huỷ§7, §e+" + perks.rewardBonusPct() + "% §7thưởng");
            }
            Message.line(source, "§7Kho rank: §e/khorank §8| §7Rank shop: §e/rank §8| §7Vé: §e/shopvip");
        });
        return 1;
    }

    // ---------------- admin ----------------

    private static int adminPerf(CommandSourceStack source) {
        if (!allowed(source, "admin.perf")) {
            return Message.noPermission(source);
        }
        var db = RankQuestAPI.database();
        Message.line(source, "§6§lHIỆU NĂNG DB");
        Message.line(source, "§7pendingTasks: §e" + db.pendingTasks());
        Message.line(source, "§7Task DB chậm nhất: §e" + db.slowestTaskMs() + " ms");
        Message.line(source, "§7db.sync trên server thread: §e" + db.serverSyncCalls());
        return 1;
    }

    private static int adminReload(CommandSourceStack source) {
        if (!allowed(source, "config.reload")) {
            return Message.noPermission(source);
        }
        RankQuestAPI.config().reload();
        RankQuestAPI.database().audit(source.getTextName(), "config.reload", null,
                "admin=" + RankQuestAPI.config().adminCount() + ",bot=" + RankQuestAPI.config().botCount(), "OK");
        source.sendSuccess(() -> Component.literal("§aĐã tải lại config: §e" + RankQuestAPI.config().adminCount()
                + " admin§7, §e" + RankQuestAPI.config().botCount() + " bot§7."), true);
        return 1;
    }

    private static int adminChange(CommandContext<CommandSourceStack> ctx, String action) {
        CommandSourceStack source = ctx.getSource();
        if (!allowed(source, "point." + action)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        java.math.BigDecimal amount;
        try {
            amount = PointAmount.parse(StringArgumentType.getString(ctx, "amount"));
        } catch (IllegalArgumentException e) {
            Message.line(source, "§cSố Point không hợp lệ: " + e.getMessage());
            return 1;
        }
        String actor = source.getTextName();
        EconomyManager eco = RankQuestAPI.economy();

        EconomyManager.DecimalResult result = switch (action) {
            case "give" -> eco.addDecimalSync(target, amount, "admin.give", null, actor);
            case "take" -> eco.subtractDecimalSync(target, amount, "admin.take", null, actor);
            default -> eco.setDecimalSync(target, amount, "admin.set", null, actor);
        };

        if (result.ok()) {
            Message.line(source, "§aĐã " + verb(action) + " §e" + PointAmount.format(amount) + " Point "
                    + preposition(action) + " §e" + target + "§a. Số dư mới: §e"
                    + PointAmount.format(result.balance()));
            RankQuestAPI.database().audit(actor, "point." + action, target,
                    "amount=" + PointAmount.format(amount) + ",after=" + PointAmount.format(result.balance()), "OK");
        } else {
            Message.line(source, "§cKhông thực hiện được: §7" + result.error());
            RankQuestAPI.database().audit(actor, "point." + action, target,
                    "amount=" + amount, "FAIL: " + result.error());
        }
        return 1;
    }

    private static String verb(String action) {
        return switch (action) {
            case "give" -> "cộng";
            case "take" -> "trừ";
            default -> "đặt";
        };
    }

    private static String preposition(String action) {
        return switch (action) {
            case "give" -> "cho";
            case "take" -> "của";
            default -> "cho";
        };
    }

    // ---------------- /pay ----------------

    private static int pay(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (source.getEntity() == null) {
            Message.line(source, "§cConsole không dùng được /pay. Dùng /rq admin give.");
            return 1;
        }
        String sender = source.getTextName();
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        java.math.BigDecimal amount;
        try {
            // /pay ho tro hậu tố K/M (50k, 1m, 1.5m...) - không đổi thuế hiện tại
            amount = PointAmount.parseFlexible(StringArgumentType.getString(ctx, "amount"));
        } catch (IllegalArgumentException e) {
            Message.line(source, "§cSố tiền không hợp lệ! Ví dụ: 50k, 1m, 1.5m");
            return 1;
        }
        if (!payCooldownOk(sender)) {
            Message.line(source, "§cChuyển tiền đang quá nhanh, chờ chút rồi thử lại nhé.");
            return 1;
        }

        if (target.isEmpty()) {
            Message.line(source, "§cTên người nhận không hợp lệ.");
            return 1;
        }
        if (NameKey.same(sender, target)) {
            Message.line(source, "§cKhông thể tự chuyển Point cho chính mình.");
            return 1;
        }
        if (RankQuestAPI.permissions().isBot(target)) {
            Message.line(source, "§cKhông thể chuyển Point cho bot.");
            return 1;
        }

        var server = RankQuestAPI.server();
        boolean online = server != null && server.getPlayerList().getPlayerByName(target) != null;
        if (online) {
            submitPay(source, sender, target, amount);
            return 1;
        }
        // Kiểm tra "đã từng vào server" bất đồng bộ - không block server thread
        boolean scheduled = RankQuestAPI.economy().hasPlayedAsync(target, played -> {
            if (played) {
                submitPay(source, sender, target, amount);
            } else {
                Message.line(source, "§cNgười chơi §e" + target + " §cchưa từng vào server này.");
            }
        });
        if (!scheduled) {
            Message.line(source, "§cHệ thống kinh tế chưa sẵn sàng, thử lại sau.");
        }
        return 1;
    }

    /** Chống spam chuyển tiền: tối đa 1 /pay mỗi 1 giây cho mỗi người gửi. */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> PAY_COOLDOWN =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean payCooldownOk(String sender) {
        long now = System.currentTimeMillis();
        String key = NameKey.of(sender);
        Long last = PAY_COOLDOWN.put(key, now);
        PAY_COOLDOWN.entrySet().removeIf(e -> now - e.getValue() > 10_000L);
        return last == null || now - last >= 1_000L;
    }

    /** Gửi giao dịch /pay qua TransactionService (đã kiểm tra đầu vào xong). */
    private static void submitPay(CommandSourceStack source, String sender, String target,
                                  java.math.BigDecimal amount) {

        // Mọi giao dịch Point đi qua TransactionService: thuế /pay (0,5% từ 500.000)
        // do TaxService tính, không tự trừ ở đây.
        if (!RankQuestAPI.isServiceReady()) {
            Message.line(source, "§cHệ thống kinh tế chưa sẵn sàng, thử lại sau.");
            return;
        }
        if (true) {
            com.rankquest.api.economy.TransactionRequest request =
                    com.rankquest.api.economy.TransactionRequest.builder()
                            .from(com.rankquest.api.economy.AccountRef.playerWallet(sender))
                            .to(com.rankquest.api.economy.AccountRef.playerWallet(target))
                            .amount(amount)
                            .type(com.rankquest.api.economy.TransactionType.TRANSFER)
                            .taxCategory(com.rankquest.api.tax.TaxCategory.TRANSFER_TAX)
                            .reason("player.pay")
                            .idempotencyKey("pay:" + NameKey.of(sender) + ":" + NameKey.of(target)
                                    + ":" + java.util.UUID.randomUUID())
                            .actor(sender)
                            .meta("income_source", com.rankquest.api.tax.IncomeSource.PLAYER_PAY)
                            .build();
            RankQuestAPI.transactions().executeAsync(request, result -> {
                if (result.ok()) {
                    String message = "§aĐã chuyển §e" + PointAmount.format(amount)
                            + " Point §a cho §e" + target;
                    if (result.taxCharged()) {
                        message += " §7(thuế §c" + PointAmount.format(result.taxAmount())
                                + " Point§7, tổng trừ §e"
                                + PointAmount.format(result.paidBySource()) + " Point§7)";
                    }
                    Message.line(source, message + "§a. Số dư của bạn: §e"
                            + PointAmount.format(result.sourceAfter()));
                    var srv = RankQuestAPI.server();
                    var receiver = srv == null ? null
                            : srv.getPlayerList().getPlayerByName(target);
                    if (receiver != null) {
                        receiver.sendSystemMessage(Component.literal("§aBạn nhận được §e"
                                + PointAmount.format(result.receivedByTarget())
                                + " Point §atừ §e" + sender + "§a."));
                    }
                } else {
                    Message.line(source, "§cKhông chuyển được: §7" + result.error());
                }
            });
        }
    }

    private static boolean allowed(CommandSourceStack source, String action) {
        boolean console = source.getEntity() == null;
        String actor = source.getTextName();
        if (RankQuestAPI.permissions().isAdminOrConsole(actor, console)) {
            return true;
        }
        RankQuestAPI.database().audit(actor, action, null, null, "DENIED");
        return false;
    }
}
