package com.rankquest.taixiu;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.NameKey;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

public final class TaiXiuCommands {

    private static final AtomicLong LAST_WEBHOOK_TEST_AT = new AtomicLong();

    private TaiXiuCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("taixiu")
                .executes(context -> reply(context.getSource(), helpText()))
                .then(Commands.literal("tai")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> placeBet(context.getSource(), "TAI",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("xiu")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> placeBet(context.getSource(), "XIU",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("info").executes(context -> info(context.getSource())))
                .then(Commands.literal("lichsu")
                        .executes(context -> history(context.getSource(), 10))
                        .then(Commands.argument("limit", IntegerArgumentType.integer(1, 20))
                                .executes(context -> history(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "limit")))))
                .then(Commands.literal("verify")
                        .then(Commands.argument("session", LongArgumentType.longArg(1))
                                .executes(context -> verify(context.getSource(),
                                        LongArgumentType.getLong(context, "session")))))
                .then(Commands.literal("luatchoi").executes(context -> rules(context.getSource()))));

        CommandRegistry.addRqGroup("taixiu", group -> group
                .then(Commands.literal("reload").executes(context -> reload(context.getSource())))
                .then(Commands.literal("verify")
                        .then(Commands.argument("session", LongArgumentType.longArg(1))
                                .executes(context -> adminVerify(context.getSource(),
                                        LongArgumentType.getLong(context, "session")))))
                .then(Commands.literal("state")
                        .then(Commands.literal("on").executes(context -> setState(context.getSource(), true)))
                        .then(Commands.literal("off").executes(context -> setState(context.getSource(), false))))
                .then(Commands.literal("settime")
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(10, 604_800))
                                .executes(context -> setTime(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "seconds")))))
                .then(Commands.literal("setresult")
                        .then(Commands.argument("die1", IntegerArgumentType.integer(1, 6))
                                .then(Commands.argument("die2", IntegerArgumentType.integer(1, 6))
                                        .then(Commands.argument("die3", IntegerArgumentType.integer(1, 6))
                                                .executes(context -> setCurrentResult(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "die1"),
                                                        IntegerArgumentType.getInteger(context, "die2"),
                                                        IntegerArgumentType.getInteger(context, "die3")))))))
                .then(Commands.literal("void").executes(context -> voidCurrent(context.getSource())))
                .then(bankCommands())
                .then(webhookCommands()));
        CommandRegistry.addRqGroup("bank", group -> group
                .executes(context -> bank(context.getSource(), "xem", 0))
                .then(Commands.literal("xem").executes(context -> bank(context.getSource(), "xem", 0)))
                .then(Commands.literal("them")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> bank(context.getSource(), "them",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("rut")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> bank(context.getSource(), "rut",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("dat")
                        .then(Commands.argument("amount", LongArgumentType.longArg(0))
                                .executes(context -> bank(context.getSource(), "dat",
                                        LongArgumentType.getLong(context, "amount"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> bankCommands() {
        return Commands.literal("bank")
                .executes(context -> bank(context.getSource(), "xem", 0))
                .then(Commands.literal("xem").executes(context -> bank(context.getSource(), "xem", 0)))
                .then(Commands.literal("them")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> bank(context.getSource(), "them",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("rut")
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> bank(context.getSource(), "rut",
                                        LongArgumentType.getLong(context, "amount")))))
                .then(Commands.literal("dat")
                        .then(Commands.argument("amount", LongArgumentType.longArg(0))
                                .executes(context -> bank(context.getSource(), "dat",
                                        LongArgumentType.getLong(context, "amount")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> webhookCommands() {
        return Commands.literal("webhook")
                .then(Commands.literal("status").executes(context -> webhookStatus(context.getSource())))
                .then(Commands.literal("test").executes(context -> webhookTest(context.getSource())))
                .then(Commands.literal("retry").executes(context -> webhookRetry(context.getSource())));
    }

    private static int placeBet(CommandSourceStack source, String side, long amount) {
        if (source.getEntity() == null) {
            return reply(source, TaiXiuMessages.PREFIX + "§cLệnh này chỉ dùng trong game.");
        }
        String player = NameKey.of(source.getTextName());
        RankQuestAPI.database().async("taixiu.bet", () -> {
            BetService.Result result = TaiXiuModule.betService().bet(player, side, amount);
            if (result.status() != BetService.Status.ACCEPTED) {
                reply(source, betMessage(result.status()));
            }
        });
        return 1;
    }

    private static int info(CommandSourceStack source) {
        String player = source.getEntity() == null ? "" : NameKey.of(source.getTextName());
        RankQuestAPI.database().async("taixiu.info", () -> {
            try {
                TaiXiuRepository repository = TaiXiuModule.repository();
                TaiXiuRepository.SessionRecord session = repository.latestSession().orElse(null);
                if (session == null) {
                    reply(source, TaiXiuMessages.NO_SESSION);
                    return;
                }
                List<TaiXiuRepository.BetRecord> bets = repository.listBets(session.id(), null);
                var ownBet = player.isEmpty() ? null
                        : repository.findBet(session.id(), player).orElse(null);
                for (String line : infoMessages(session, bets, ownBet,
                        currentDisplay(), exposeSeed(), System.currentTimeMillis())) {
                    reply(source, line);
                }
            } catch (SQLException | ArithmeticException e) {
                reply(source, TaiXiuMessages.PREFIX + "§cKhông đọc được thông tin phiên.");
            }
        });
        return 1;
    }

    private static int history(CommandSourceStack source, int limit) {
        RankQuestAPI.database().async("taixiu.history", () -> {
            try {
                List<TaiXiuRepository.SessionRecord> sessions =
                        TaiXiuModule.repository().recentSessions(limit);
                if (sessions.isEmpty()) {
                    reply(source, TaiXiuMessages.NO_SESSION);
                    return;
                }
                for (TaiXiuRepository.SessionRecord session : sessions) {
                    reply(source, historyLine(session, exposeSeed()));
                }
            } catch (SQLException e) {
                reply(source, TaiXiuMessages.PREFIX + "§cKhông đọc được lịch sử.");
            }
        });
        return 1;
    }

    private static int verify(CommandSourceStack source, long sessionId) {
        if (!exposeSeed()) {
            return reply(source, TaiXiuMessages.VERIFY_UNAVAILABLE);
        }
        RankQuestAPI.database().async("taixiu.verify", () -> {
            try {
                TaiXiuEngine.Verification verification = TaiXiuModule.engine().verify(sessionId);
                for (String line : playerVerifyMessages(sessionId, verification, true)) {
                    reply(source, line);
                }
            } catch (SQLException e) {
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể xác minh phiên.");
            }
        });
        return 1;
    }

    /** Lenh rieng cua admin: tinh lai tu seed trong DB, khong in seed/hash. */
    private static int adminVerify(CommandSourceStack source, long sessionId) {
        if (!requireAdmin(source, "verify")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.verify.admin", () -> {
            try {
                TaiXiuEngine.Verification verification = TaiXiuModule.engine().verify(sessionId);
                audit(actor, "verify", "session:" + sessionId, verification.status().name());
                reply(source, adminVerifyText(sessionId, verification));
            } catch (SQLException e) {
                audit(actor, "verify", "session:" + sessionId, "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể kiểm phiên.");
            }
        });
        return 1;
    }

    private static int rules(CommandSourceStack source) {
        for (String line : rulesMessages(exposeSeed())) {
            reply(source, line);
        }
        return 1;
    }

    static String helpText() {
        return "§eDùng /taixiu tai|xiu <số>, info, lichsu"
                + (exposeSeed() ? ", verify" : "") + ", luatchoi.";
    }

    static List<String> infoMessages(TaiXiuRepository.SessionRecord session,
                                     List<TaiXiuRepository.BetRecord> bets,
                                     TaiXiuRepository.BetRecord ownBet,
                                     DisplayState display, boolean exposeSeed, long now) {
        long tai = sumSide(bets, "TAI");
        long xiu = sumSide(bets, "XIU");
        List<String> lines = new ArrayList<>();
        lines.add(TaiXiuMessages.PREFIX + "§ePhiên #" + session.id() + " §7"
                + session.state() + " §8| " + countdownText(session, display, now));
        lines.add(TaiXiuMessages.PREFIX + "§cTài: " + tai + " §8| §9Xỉu: " + xiu
                + " §8| §7cược của bạn: "
                + (ownBet == null ? "chưa cược" : ownBet.side() + " " + ownBet.amount()));
        if (exposeSeed) {
            lines.add(TaiXiuMessages.PREFIX + "§7Seed hash: §f" + session.seedHash());
        }
        return lines;
    }

    static String historyLine(TaiXiuRepository.SessionRecord session, boolean exposeSeed) {
        String result = session.result() == null ? "—"
                : session.result() + " " + session.total();
        String line = TaiXiuMessages.PREFIX + "§e#" + session.id() + " §7"
                + session.state() + " §8| §f" + result;
        if (exposeSeed) {
            line = line + " §8| §7hash " + session.seedHash();
        }
        return line;
    }

    static List<String> rulesMessages(boolean exposeSeed) {
        if (!exposeSeed) {
            return List.of(TaiXiuMessages.PREFIX
                    + "§eTài 11–17, Xỉu 4–10; tổng 3/18 là SPECIAL và nhà cái ăn.",
                    TaiXiuMessages.RULES_HONEST);
        }
        return List.of(TaiXiuMessages.PREFIX
                + "§eTài 11–17, Xỉu 4–10; tổng 3/18 là SPECIAL và nhà cái ăn.",
                TaiXiuMessages.PREFIX
                        + "§7Provably fair chỉ chứng minh kết quả không bị sửa sau khi "
                        + "công bố seed_hash; không chứng minh người vận hành không thể xem "
                        + "seed trước.");
    }

    static List<String> playerVerifyMessages(long sessionId,
                                             TaiXiuEngine.Verification verification,
                                             boolean exposeSeed) {
        if (!exposeSeed) {
            return List.of(TaiXiuMessages.VERIFY_UNAVAILABLE);
        }
        List<String> lines = new ArrayList<>();
        lines.add(TaiXiuMessages.PREFIX + "Phiên #" + sessionId + ": "
                + conclusion(verification.status()));
        TaiXiuRepository.SessionRecord session = verification.session();
        if (session != null && "SETTLED".equals(session.state())
                && session.seedRevealed() != null) {
            lines.add(TaiXiuMessages.PREFIX + "§7Seed: §f" + session.seedRevealed()
                    + " §8| §7Hash: §f" + session.seedHash());
        }
        return lines;
    }

    /** Ket luan cho admin: chi KHOP/KHONG KHOP/CAN THIEP + xuc xac, khong bao gio co seed. */
    static String adminVerifyText(long sessionId, TaiXiuEngine.Verification verification) {
        String head = TaiXiuMessages.PREFIX + "§ePhiên #" + sessionId + ": "
                + conclusion(verification.status());
        TaiXiuRepository.SessionRecord session = verification.session();
        if (session == null || session.dice1() == null) {
            return head;
        }
        return head + " §8| §7xúc xắc §f" + session.dice1() + " - " + session.dice2()
                + " - " + session.dice3() + " §7(tổng " + session.total() + ")";
    }

    static String conclusion(TaiXiuEngine.VerifyStatus status) {
        return switch (status) {
            case MATCH -> TaiXiuMessages.VERIFY_MATCH;
            case MISMATCH -> TaiXiuMessages.VERIFY_MISMATCH;
            case ADMIN_OVERRIDE -> TaiXiuMessages.VERIFY_OVERRIDE;
            case NOT_SETTLED -> "§ePhiên chưa tất toán; chưa kiểm được.";
            case NOT_FOUND -> "§cKhông tìm thấy phiên.";
        };
    }

    static boolean exposeSeed() {
        try {
            return TaiXiuModule.configStore().current().fairness.exposeSeed;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static DisplayState currentDisplay() {
        try {
            return TaiXiuModule.display().current();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int reload(CommandSourceStack source) {
        if (!requireAdmin(source, "reload")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.reload", () -> {
            TaiXiuModule.configStore().reload();
            WebhookConfig webhookConfig = TaiXiuModule.webhookConfigStore().reload();
            TaiXiuModule.auditWebhookConfig(webhookConfig);
            if (TaiXiuModule.webhookWorker() != null) {
                TaiXiuModule.webhookWorker().resetAuthorizationAlert();
            }
            audit(actor, "reload", "config", "OK");
            reply(source, TaiXiuMessages.PREFIX + "§aĐã nạp lại cấu hình.");
        });
        return 1;
    }

    private static int setState(CommandSourceStack source, boolean enabled) {
        if (!requireAdmin(source, "state")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.state", () -> {
            try {
                TaiXiuModule.engine().setGameState(enabled);
                audit(actor, "state", "state", enabled ? "on" : "off");
                reply(source, TaiXiuMessages.PREFIX + "§aĐã đặt trạng thái "
                        + (enabled ? "on" : "off") + ".");
            } catch (Exception e) {
                audit(actor, "state", "state", "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông lưu được trạng thái.");
            }
        });
        return 1;
    }

    private static int setTime(CommandSourceStack source, int seconds) {
        if (!requireAdmin(source, "settime")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.settime", () -> {
            try {
                TaiXiuModule.engine().setNextDurationSeconds(seconds);
                audit(actor, "settime", "next-session", "seconds=" + seconds);
                reply(source, TaiXiuMessages.PREFIX + "§aPhiên kế tiếp kéo dài " + seconds
                        + " giây; muốn giữ lâu dài hãy sửa config.json.");
            } catch (RuntimeException e) {
                audit(actor, "settime", "next-session", "DENIED");
                reply(source, TaiXiuMessages.PREFIX + "§cThời lượng không hợp lệ.");
            }
        });
        return 1;
    }

    private static int setCurrentResult(CommandSourceStack source, int die1, int die2, int die3) {
        if (!requireAdmin(source, "setresult")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.setresult", () -> {
            try {
                TaiXiuRepository.SessionRecord session =
                        TaiXiuModule.repository().latestSession().orElse(null);
                if (session == null) {
                    reply(source, TaiXiuMessages.NO_SESSION);
                    return;
                }
                TaiXiuEngine.AdvanceResult result =
                        TaiXiuModule.engine().setResult(session.id(), die1, die2, die3);
                audit(actor, "setresult", "session:" + session.id(),
                        "dice=" + die1 + "," + die2 + "," + die3);
                reply(source, result.status() == TaiXiuEngine.AdvanceStatus.SETTLED
                        || result.status() == TaiXiuEngine.AdvanceStatus.WAITING_FOR_PAYOUT
                        ? TaiXiuMessages.PREFIX + "§aKết quả phiên #" + session.id()
                        + " đã được ghi, có gắn cờ can thiệp admin."
                        : TaiXiuMessages.PREFIX + "§cPhiên không còn nhận kết quả can thiệp.");
            } catch (Exception e) {
                audit(actor, "setresult", "current-session", "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể ghi kết quả.");
            }
        });
        return 1;
    }

    private static int voidCurrent(CommandSourceStack source) {
        if (!requireAdmin(source, "void")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.void", () -> {
            try {
                TaiXiuEngine.AdvanceResult result = TaiXiuModule.engine().voidCurrent();
                audit(actor, "void", result.sessionId() == null ? null : "session:" + result.sessionId(),
                        result.status().name());
                reply(source, result.status() == TaiXiuEngine.AdvanceStatus.VOIDED
                        ? TaiXiuMessages.PREFIX + "§aĐã hủy phiên và hoàn cược."
                        : TaiXiuMessages.PREFIX + "§eKhông thể hủy phiên hiện tại lúc này.");
            } catch (Exception e) {
                audit(actor, "void", "current-session", "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể hủy phiên.");
            }
        });
        return 1;
    }

    private static int bank(CommandSourceStack source, String operation, long amount) {
        if (!requireAdmin(source, "bank." + operation)) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.bank", () -> {
            try {
                long before = TaiXiuModule.repository().bankBalance();
                if ("xem".equals(operation)) {
                    reply(source, TaiXiuMessages.PREFIX + "§7Quỹ hiện tại: §e" + before + " Point.");
                    audit(actor, "bank.xem", "bank", "balance=" + before);
                    return;
                }
                long delta = switch (operation) {
                    case "them" -> amount;
                    case "rut" -> -amount;
                    case "dat" -> Math.subtractExact(amount, before);
                    default -> throw new IllegalArgumentException("Invalid bank operation");
                };
                long after = Math.addExact(before, delta);
                if (after < 0) {
                    throw new IllegalArgumentException("Bank cannot be withdrawn below zero");
                }
                TaiXiuModule.repository().inTransaction(() ->
                        TaiXiuModule.repository().adjustBank(delta, "ADMIN_" + operation.toUpperCase(),
                                "admin:" + UUID.randomUUID(), actor,
                                System.currentTimeMillis()));
                audit(actor, "bank." + operation, "bank", "delta=" + delta + ",balance=" + after);
                reply(source, TaiXiuMessages.PREFIX + "§aQuỹ mới: §e" + after + " Point.");
            } catch (Exception e) {
                audit(actor, "bank." + operation, "bank", "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể cập nhật quỹ.");
            }
        });
        return 1;
    }

    private static int webhookStatus(CommandSourceStack source) {
        if (!requireAdmin(source, "webhook.status")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.webhook.status", () -> {
            try {
                WebhookConfig config = TaiXiuModule.webhookConfigStore().current();
                config.validate();
                String host = WebhookRedactor.maskUrl(config.url);
                long pending = TaiXiuModule.repository().outboxCount("PENDING");
                long sent = TaiXiuModule.repository().outboxCount("SENT");
                long dead = TaiXiuModule.repository().outboxCount("DEAD");
                String lastError = TaiXiuModule.repository().listOutbox(null, 1_000).stream()
                        .filter(row -> row.lastError() != null)
                        .reduce((first, second) -> second)
                        .map(row -> WebhookRedactor.sanitize(
                                row.lastError(), config.url, config.secret))
                        .orElse("none");
                reply(source, TaiXiuMessages.PREFIX + "§7Webhook: "
                        + (config.enabled ? "§aON" : "§cOFF") + " §8| §7Host: §f" + host
                        + " §8| §7Format: §f" + config.format);
                reply(source, TaiXiuMessages.PREFIX + "§7PENDING " + pending + " §8| §7SENT "
                        + sent + " §8| §7DEAD " + dead + " §8| §7Lỗi gần nhất: §f" + lastError);
                audit(actor, "webhook.status", "webhook",
                        "enabled=" + config.enabled + ",host=" + host);
            } catch (SQLException e) {
                reply(source, TaiXiuMessages.PREFIX + "§cKhông đọc được trạng thái webhook.");
            }
        });
        return 1;
    }

    private static int webhookTest(CommandSourceStack source) {
        if (!requireAdmin(source, "webhook.test")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.webhook.test", () -> {
            WebhookConfig config = TaiXiuModule.webhookConfigStore().current();
            config.validate();
            long now = System.currentTimeMillis();
            long previous = LAST_WEBHOOK_TEST_AT.get();
            if (previous != 0 && now - previous < 30_000) {
                reply(source, TaiXiuMessages.PREFIX + "§cChờ 30 giây giữa các lần test webhook.");
                audit(actor, "webhook.test", "webhook", "RATE_LIMITED");
                return;
            }
            if (!config.enabled || TaiXiuModule.webhookWorker() == null) {
                reply(source, TaiXiuMessages.PREFIX + "§cWebhook đang tắt hoặc worker chưa sẵn sàng.");
                audit(actor, "webhook.test", "webhook", "DISABLED");
                return;
            }
            LAST_WEBHOOK_TEST_AT.set(now);
            String eventId = UUID.randomUUID().toString();
            String payload = new WebhookPayloadBuilder(
                    TaiXiuModule.webhookConfigStore()::current,
                    () -> TaiXiuModule.configStore().current().fairness.exposeSeed)
                    .testPayload(eventId, now);
            TaiXiuRepository.OutboxRecord testEvent = new TaiXiuRepository.OutboxRecord(
                    0, eventId, "test", null, payload, now, 0, now, "PENDING", null, null);
            try {
                TaiXiuModule.webhookWorker().sendTest(testEvent, result -> {
                    String detail = result.type() == WebhookTransport.ResultType.RESPONSE
                            ? "HTTP " + result.statusCode() : result.safeError();
                    audit(actor, "webhook.test", "webhook",
                            WebhookRedactor.sanitize(detail, config.url, config.secret));
                    reply(source, TaiXiuMessages.PREFIX + "§7Webhook test: §f" + detail);
                });
            } catch (RejectedExecutionException e) {
                audit(actor, "webhook.test", "webhook", "WORKER_STOPPED");
                reply(source, TaiXiuMessages.PREFIX + "§cWebhook worker đã dừng.");
            }
        });
        return 1;
    }

    private static int webhookRetry(CommandSourceStack source) {
        if (!requireAdmin(source, "webhook.retry")) {
            return 0;
        }
        String actor = source.getTextName();
        RankQuestAPI.database().async("taixiu.webhook.retry", () -> {
            try {
                int count = TaiXiuModule.repository().retryDeadOutbox(System.currentTimeMillis());
                audit(actor, "webhook.retry", "outbox", "count=" + count);
                reply(source, TaiXiuMessages.PREFIX + "§aĐã đưa " + count
                        + " sự kiện DEAD về hàng chờ.");
            } catch (SQLException e) {
                audit(actor, "webhook.retry", "outbox", "FAILED");
                reply(source, TaiXiuMessages.PREFIX + "§cKhông thể thử lại webhook.");
            }
        });
        return 1;
    }

    private static boolean requireAdmin(CommandSourceStack source, String action) {
        String actor = source.getTextName();
        boolean allowed = RankQuestAPI.permissions().isAdminOrConsole(
                actor, source.getEntity() == null);
        RankQuestAPI.database().audit(actor, "taixiu." + action, null, "",
                allowed ? "ALLOWED" : "DENIED");
        if (!allowed) {
            source.sendFailure(Component.literal(TaiXiuMessages.NO_PERMISSION));
        }
        return allowed;
    }

    private static void audit(String actor, String action, String target, String result) {
        RankQuestAPI.database().audit(actor, "taixiu." + action, target, result, result);
    }

    private static int reply(CommandSourceStack source, String message) {
        MinecraftServer server = TaiXiuModule.server();
        if (server != null) {
            server.execute(() -> source.sendSuccess(() -> Component.literal(message), false));
        }
        return 1;
    }

    /** Cung mot nguon su that voi bossbar: doc DisplayState da cong bo, khong tu tinh. */
    static String countdownText(TaiXiuRepository.SessionRecord session, DisplayState display,
                                long now) {
        if (display == null || !display.active() || display.sessionId() != session.id()) {
            return "§7còn " + CountdownRenderer.secondsRemaining(session.closesAt(), now) + " giây";
        }
        long seconds = CountdownRenderer.secondsRemaining(
                CountdownRenderer.deadlineMs(display), now);
        return switch (display.state()) {
            case OPEN -> "§7còn §e" + seconds + "s§7 để đặt cược"
                    + (display.acceptingBets() ? "" : " §8(tạm đóng)");
            case LOCKED -> "§7đã khoá cược, kết quả sau §e" + seconds + "s";
            case RESULTED -> "§7đang trả thưởng";
            case NONE -> "§8—";
        };
    }

    private static long sumSide(List<TaiXiuRepository.BetRecord> bets, String side) {
        return bets.stream().filter(bet -> side.equals(bet.side()))
                .mapToLong(TaiXiuRepository.BetRecord::amount).reduce(0L, Math::addExact);
    }

    private static String betMessage(BetService.Status status) {
        return switch (status) {
            case DISABLED -> TaiXiuMessages.DISABLED;
            case NO_SESSION -> TaiXiuMessages.NO_SESSION;
            case LOCKED -> TaiXiuMessages.BET_LOCKED;
            case PERMISSION_DENIED -> TaiXiuMessages.NO_PERMISSION;
            case INVALID_AMOUNT -> TaiXiuMessages.PREFIX + "§cSố tiền hoặc cửa cược không hợp lệ.";
            case DUPLICATE -> TaiXiuMessages.BET_DUPLICATE;
            case COOLDOWN -> TaiXiuMessages.PREFIX + "§cBạn thao tác quá nhanh.";
            case RECOVERY_PENDING -> TaiXiuMessages.PREFIX + "§eĐang khôi phục cược, hãy thử lại sau.";
            case POOL_LIMIT -> TaiXiuMessages.PREFIX + "§cĐã đạt giới hạn tổng cược của phiên.";
            case BANK_CLOSED -> TaiXiuMessages.BET_BANK_CLOSED;
            case EXPOSURE_LIMIT -> TaiXiuMessages.BET_EXPOSURE_LIMIT;
            case DAILY_LIMIT -> TaiXiuMessages.BET_DAILY_LIMIT;
            case INSUFFICIENT_POINTS -> TaiXiuMessages.INSUFFICIENT_POINTS;
            case ERROR -> TaiXiuMessages.PREFIX + "§cKhông thể xử lý cược lúc này.";
            case ACCEPTED -> TaiXiuMessages.BET_ACCEPTED;
        };
    }
}
