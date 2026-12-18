package com.rankquest.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionService;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxService;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import com.rankquest.util.Suggest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Lenh quan tri tap trung: /core tax ... va /core economy ...
 *
 * <p>Tat ca deu can quyen admin/console, ghi audit log va bao loi ro rang.</p>
 */
public final class CoreAdminCommands {

    private CoreAdminCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("core")
                .then(Commands.literal("tax")
                        .executes(ctx -> taxInfo(ctx.getSource()))
                        .then(Commands.literal("info").executes(ctx -> taxInfo(ctx.getSource())))
                        .then(Commands.literal("reload").executes(ctx -> taxReload(ctx.getSource())))
                        .then(Commands.literal("enable")
                                .executes(ctx -> taxToggle(ctx.getSource(), "", true))
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .executes(ctx -> taxToggle(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "category"), true))))
                        .then(Commands.literal("disable")
                                .executes(ctx -> taxToggle(ctx.getSource(), "", false))
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .executes(ctx -> taxToggle(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "category"), false))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .then(Commands.argument("rate", StringArgumentType.word())
                                                .executes(ctx -> taxSet(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "category"),
                                                        StringArgumentType.getString(ctx, "rate"))))))
                        .then(Commands.literal("increase")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .then(Commands.argument("amount", StringArgumentType.word())
                                                .executes(ctx -> taxChange(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "category"),
                                                        StringArgumentType.getString(ctx, "amount"), true)))))
                        .then(Commands.literal("decrease")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .then(Commands.argument("amount", StringArgumentType.word())
                                                .executes(ctx -> taxChange(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "category"),
                                                        StringArgumentType.getString(ctx, "amount"), false)))))
                        .then(Commands.literal("reset")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .executes(ctx -> taxReset(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "category")))))
                        .then(Commands.literal("exemption")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("player", StringArgumentType.word())
                                                .suggests(Suggest.players())
                                                .executes(ctx -> taxExemption(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "player"), true))))
                                .then(Commands.literal("remove")
                                        .then(Commands.argument("player", StringArgumentType.word())
                                                .suggests(Suggest.players())
                                                .executes(ctx -> taxExemption(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "player"),
                                                        false)))))
                        .then(Commands.literal("minimum")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests(CoreAdminCommands::suggestCategories)
                                        .then(Commands.argument("amount", StringArgumentType.word())
                                                .executes(ctx -> taxMinimum(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "category"),
                                                        StringArgumentType.getString(ctx, "amount"))))))
                        .then(Commands.literal("routing")
                                .then(Commands.argument("bank_percent", StringArgumentType.word())
                                        .then(Commands.argument("burn_percent", StringArgumentType.word())
                                                .executes(ctx -> taxRouting(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "bank_percent"),
                                                        StringArgumentType.getString(ctx, "burn_percent"))))))
                        .then(Commands.literal("modifier")
                                .executes(ctx -> taxModifierInfo(ctx.getSource()))
                                .then(Commands.literal("on").executes(ctx -> taxModifierToggle(ctx.getSource(), true)))
                                .then(Commands.literal("off").executes(ctx -> taxModifierToggle(ctx.getSource(), false)))
                                .then(Commands.literal("limit")
                                        .then(Commands.argument("percent", StringArgumentType.word())
                                                .executes(ctx -> taxModifierLimit(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "percent"))))))
                        .then(Commands.literal("income")
                                .executes(ctx -> taxIncomeInfo(ctx.getSource()))
                                .then(Commands.literal("interval")
                                        .then(Commands.argument("days", IntegerArgumentType.integer(1, 365))
                                                .executes(ctx -> taxIncomeInterval(ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "days")))))
                                .then(Commands.literal("collect")
                                        .then(Commands.argument("player", StringArgumentType.word())
                                                .suggests(Suggest.players())
                                                .executes(ctx -> taxIncomeCollect(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "player")))))
                                .then(Commands.literal("sources")
                                        .then(Commands.argument("source", StringArgumentType.word())
                                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                        TaxCommands.incomeSources(), builder))
                                                .executes(ctx -> taxIncomeSources(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "source")))))))
                .then(Commands.literal("economy")
                        .executes(ctx -> economyInfo(ctx.getSource()))
                        .then(Commands.literal("info").executes(ctx -> economyInfo(ctx.getSource())))
                        .then(Commands.literal("balance")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .suggests(Suggest.players())
                                        .executes(ctx -> economyBalance(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player")))))
                        .then(Commands.literal("transactions")
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .suggests(Suggest.players())
                                        .executes(ctx -> economyTransactions(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"), 10))
                                        .then(Commands.argument("limit", IntegerArgumentType.integer(1, 50))
                                                .executes(ctx -> economyTransactions(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "limit"))))))));
    }

    // ---------------- tax ----------------

    private static int taxInfo(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TaxService taxes = RankQuestAPI.taxes();
        Message.line(source, "§6§lTHUẾ §7- core tax");
        Message.line(source, "§7Trạng thái: " + (taxes.globallyEnabled() ? "§aBẬT" : "§cTẮT")
                + " §8| §7tiền tệ: §f" + taxes.currency().displayName()
                + " §8| §7làm tròn: §f" + taxes.snapshot().get("rounding"));
        Map<String, TaxPolicy> policies = taxes.policies();
        policies.forEach((category, policy) -> Message.line(source, "§8• §e" + category + "§7: "
                + describe(policy)));
        Message.line(source, "§7Miễn thuế: §f" + (taxes.exemptPlayers().isEmpty() ? "chưa có"
                : String.join(", ", taxes.exemptPlayers()))
                + " §8| §7quyền: §f" + String.join(", ", taxes.exemptPermissions()));
        Message.line(source, "§8/core tax set|increase|decrease|reset|enable|disable [category] [rate]");
        return 1;
    }

    private static int taxReload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        RankQuestAPI.taxes().reload();
        audit(source, "core.tax.reload", "tax", "OK");
        Message.line(source, "§a✔ Đã nạp lại tax.json.");
        return 1;
    }

    private static int taxToggle(CommandSourceStack source, String category, boolean enabled) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            TaxService taxes = RankQuestAPI.taxes();
            String actor = actor(source);
            if (category == null || category.isBlank()) {
                taxes.setGloballyEnabled(enabled, actor);
                audit(source, "core.tax." + (enabled ? "enable" : "disable"), "tax", "OK");
                Message.line(source, "§a✔ Đã " + (enabled ? "bật" : "tắt") + " thuế toàn bộ.");
            } else {
                taxes.setEnabled(category, enabled, actor);
                audit(source, "core.tax." + (enabled ? "enable" : "disable"), "tax:" + category, "OK");
                Message.line(source, "§a✔ Đã " + (enabled ? "bật" : "tắt") + " thuế cho §e"
                        + TaxCategoryName.normalized(category) + "§a.");
            }
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.toggle", category, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxSet(CommandSourceStack source, String category, String rateRaw) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        BigDecimal rate;
        try {
            rate = new BigDecimal(rateRaw.replace(',', '.'));
        } catch (NumberFormatException e) {
            Message.line(source, "§cTỷ lệ thuế không hợp lệ: §f" + rateRaw);
            return 0;
        }
        try {
            RankQuestAPI.taxes().setRate(category, rate, actor(source));
            audit(source, "core.tax.set", "tax:" + category, "rate=" + rate.toPlainString());
            Message.line(source, "§a✔ Thuế §e" + TaxCategoryName.normalized(category)
                    + "§a = §e" + rate.toPlainString() + "%§a.");
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.set", "tax:" + category, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxChange(CommandSourceStack source, String category, String amountRaw, boolean up) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(amountRaw.replace(',', '.'));
        } catch (NumberFormatException e) {
            Message.line(source, "§cSố thuế không hợp lệ: §f" + amountRaw);
            return 0;
        }
        try {
            TaxService taxes = RankQuestAPI.taxes();
            if (up) {
                taxes.increase(category, amount, actor(source));
            } else {
                taxes.decrease(category, amount, actor(source));
            }
            TaxPolicy policy = taxes.policy(category);
            audit(source, "core.tax." + (up ? "increase" : "decrease"), "tax:" + category,
                    "amount=" + amount.toPlainString());
            Message.line(source, "§a✔ Thuế §e" + TaxCategoryName.normalized(category) + "§a: "
                    + describe(policy));
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.change", "tax:" + category, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxReset(CommandSourceStack source, String category) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            RankQuestAPI.taxes().reset(category, actor(source));
            audit(source, "core.tax.reset", "tax:" + category, "OK");
            Message.line(source, "§a✔ Đã đưa thuế §e" + TaxCategoryName.normalized(category)
                    + "§a về mặc định trong file.");
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.reset", "tax:" + category, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxExemption(CommandSourceStack source, String player, boolean add) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(player);
        if (target.isEmpty()) {
            Message.line(source, "§cTên người chơi không hợp lệ.");
            return 0;
        }
        try {
            if (add) {
                RankQuestAPI.taxes().addExemption(target, actor(source));
            } else {
                RankQuestAPI.taxes().removeExemption(target, actor(source));
            }
            audit(source, "core.tax.exemption." + (add ? "add" : "remove"), target, "OK");
            Message.line(source, "§a✔ Đã " + (add ? "thêm" : "bỏ") + " miễn thuế cho §f" + target + "§a.");
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.exemption", target, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxMinimum(CommandSourceStack source, String category, String amount) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            BigDecimal value = PointAmount.parse(amount);
            RankQuestAPI.taxes().setMinimumAmount(category, value, actor(source));
            audit(source, "core.tax.minimum", category, "min=" + value.toPlainString());
            Message.line(source, "§a✔ Ngưỡng tối thiểu thuế §e" + category + "§a = §f"
                    + PointAmount.format(value));
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.minimum", category, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxRouting(CommandSourceStack source, String bank, String burn) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            BigDecimal bankPercent = new BigDecimal(bank.trim());
            BigDecimal burnPercent = new BigDecimal(burn.trim());
            com.rankquest.tax.TaxManager manager = RankQuestAPI.taxManager();
            if (manager == null) {
                Message.line(source, "§cCore chưa chạy TaxManager.");
                return 0;
            }
            manager.setRoutingShares(bankPercent, burnPercent, actor(source));
            audit(source, "core.tax.routing", null,
                    "bank=" + bankPercent.toPlainString() + " burn=" + burnPercent.toPlainString());
            Message.line(source, "§a✔ Phân bổ thuế: quỹ server §e"
                    + bankPercent.stripTrailingZeros().toPlainString() + "%§a, burn §e"
                    + burnPercent.stripTrailingZeros().toPlainString() + "%§a.");
            return 1;
        } catch (RuntimeException e) {
            audit(source, "core.tax.routing", null, "FAILED");
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxModifierInfo(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        var modifiers = RankQuestAPI.taxes().modifiers();
        Message.line(source, "§6§lGIẢM THUẾ BẰNG PET/MODIFIER");
        Message.line(source, "§7Trạng thái: " + (modifiers.enabled() ? "§aBẬT" : "§cTẮT")
                + " §8| §7trần giảm: §f"
                + modifiers.maximumReduction().movePointRight(2).stripTrailingZeros().toPlainString()
                + "%");
        Message.line(source, "§7Provider: §f" + modifiers.providerIds());
        Message.line(source, "§8• /core tax modifier on|off | limit <phần trăm>");
        return 1;
    }

    private static int taxModifierToggle(CommandSourceStack source, boolean enabled) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        com.rankquest.tax.TaxManager manager = RankQuestAPI.taxManager();
        if (manager == null) {
            Message.line(source, "§cCore chưa chạy TaxManager.");
            return 0;
        }
        manager.setModifierEnabled(enabled, actor(source));
        audit(source, "core.tax.modifier", null, "enabled=" + enabled);
        Message.line(source, "§a✔ Giảm thuế bằng Pet: " + (enabled ? "§aBẬT" : "§cTẮT"));
        return 1;
    }

    private static int taxModifierLimit(CommandSourceStack source, String percent) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            BigDecimal value = new BigDecimal(percent.trim());
            com.rankquest.tax.TaxManager manager = RankQuestAPI.taxManager();
            if (manager == null) {
                Message.line(source, "§cCore chưa chạy TaxManager.");
                return 0;
            }
            manager.setModifierMaximumReduction(value, actor(source));
            audit(source, "core.tax.modifier.limit", null, "percent=" + value.toPlainString());
            Message.line(source, "§a✔ Trần giảm thuế: §f"
                    + value.stripTrailingZeros().toPlainString() + "%");
            return 1;
        } catch (RuntimeException e) {
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxIncomeInfo(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        TaxService taxes = RankQuestAPI.taxes();
        Message.line(source, "§6§lTHUẾ THU NHẬP CÁ NHÂN (TNCN)");
        Message.line(source, "§7Chu kỳ thu: §f" + taxes.incomeTaxIntervalDays() + " ngày/lần");
        Message.line(source, "§7Biểu thuế: §f" + describeBrackets(taxes));
        Message.line(source, "§7Nguồn thu nhập chịu thuế: §f"
                + (taxes.taxableIncomeSources().isEmpty() ? "chưa bật (chỉ thu trên số dư)"
                : taxes.taxableIncomeSources()));
        Message.line(source, "§8• /core tax income interval <ngày> | collect <người chơi> "
                + "| sources <nguồn>");
        return 1;
    }

    private static String describeBrackets(TaxService taxes) {
        StringBuilder out = new StringBuilder();
        for (com.rankquest.api.tax.TaxBracket bracket : taxes.incomeBrackets()) {
            if (out.length() > 0) {
                out.append(" | ");
            }
            out.append(bracket.unbounded() ? "trên" : PointAmount.format(bracket.upTo()))
                    .append(": ").append(bracket.ratePercent().stripTrailingZeros().toPlainString())
                    .append('%');
        }
        return out.toString();
    }

    private static int taxIncomeInterval(CommandSourceStack source, int days) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            RankQuestAPI.taxes().setIncomeTaxIntervalDays(days, actor(source));
            audit(source, "core.tax.income.interval", null, "days=" + days);
            Message.line(source, "§a✔ Chu kỳ TNCN: §f" + days + " ngày/lần");
            return 1;
        } catch (RuntimeException e) {
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxIncomeSources(CommandSourceStack source, String incomeSource) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        try {
            java.util.List<String> current = new java.util.ArrayList<>(
                    RankQuestAPI.taxes().taxableIncomeSources());
            String normalized = com.rankquest.api.tax.IncomeSource.normalize(incomeSource);
            if (current.contains(normalized)) {
                current.remove(normalized);
            } else {
                current.add(normalized);
            }
            RankQuestAPI.taxes().setTaxableIncomeSources(current, actor(source));
            audit(source, "core.tax.income.sources", null, String.join(",", current));
            Message.line(source, "§a✔ Nguồn chịu TNCN: §f" + current);
            return 1;
        } catch (RuntimeException e) {
            Message.line(source, "§c" + e.getMessage());
            return 0;
        }
    }

    private static int taxIncomeCollect(CommandSourceStack source, String player) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        if (!RankQuestAPI.isServiceReady() || RankQuestAPI.incomeTax() == null) {
            Message.line(source, "§cDịch vụ TNCN chưa sẵn sàng.");
            return 0;
        }
        String target = NameKey.of(player);
        RankQuestAPI.incomeTax().assessAsync(target, result -> {
            audit(source, "core.tax.income.collect", target,
                    result.collected() ? "OK" : "SKIP");
            Message.line(source, (result.collected() ? "§a✔ " : "§e• ") + result.message());
        });
        return 1;
    }

    // ---------------- economy ----------------

    private static int economyInfo(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        Message.line(source, "§6§lKINH TẾ §7- core economy");
        Message.line(source, "§7Tiền tệ: §f" + RankQuestAPI.economyService().currency().displayName()
                + " §8| §7API: §fv" + RankQuestAPI.API_VERSION
                + " §8| §7schema: §fv" + RankQuestAPI.storage().schemaVersion());
        Message.line(source, "§7Lệnh: §e/core economy balance <player>§7, §e/core economy transactions <player> [limit]");
        return 1;
    }

    private static int economyBalance(CommandSourceStack source, String player) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(player);
        if (target.isEmpty()) {
            Message.line(source, "§cTên người chơi không hợp lệ.");
            return 0;
        }
        var economy = RankQuestAPI.economyService();
        economy.getBalanceAsync(AccountRef.playerWallet(target), wallet -> {
            BigDecimal bank = economy.getBalance(AccountRef.bankAccount(target));
            BigDecimal treasury = economy.getBalance(AccountRef.taxTreasury());
            Message.line(source, "§7Số dư của §f" + target + "§7: §e"
                    + PointAmount.format(wallet) + " " + economy.currency().displayName());
            Message.line(source, "§7Tài khoản ngân hàng: §e" + PointAmount.format(bank)
                    + " §8| §7quỹ thuế: §e" + PointAmount.format(treasury));
            audit(source, "core.economy.balance", target, "OK");
        });
        return 1;
    }

    private static int economyTransactions(CommandSourceStack source, String player, int limit) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(player);
        if (target.isEmpty()) {
            Message.line(source, "§cTên người chơi không hợp lệ.");
            return 0;
        }
        RankQuestAPI.scheduler().dbThenServer("core.economy.history",
                () -> RankQuestAPI.transactions().history(AccountRef.playerWallet(target), limit),
                records -> {
                    if (records == null || records.isEmpty()) {
                        Message.line(source, "§7Không có giao dịch nào cho §f" + target + "§7.");
                        return;
                    }
                    printHistory(source, target, records);
                    audit(source, "core.economy.transactions", target, "count=" + records.size());
                });
        return 1;
    }

    private static void printHistory(CommandSourceStack source, String target,
                                     List<TransactionService.TransactionRecord> records) {
        Message.line(source, "§6§lLỊCH SỬ GIAO DỊCH §7- " + target);
        for (TransactionService.TransactionRecord record : records) {
            Message.line(source, "§8• §7" + record.transactionId() + " §8| §e" + record.type()
                    + " §8| §f" + PointAmount.format(record.amount())
                    + (record.taxAmount().signum() > 0
                    ? " §7thuế §c" + PointAmount.format(record.taxAmount()) : "")
                    + " §8| §7" + record.reason());
        }
    }

    // ---------------- helper ----------------

    private static java.util.concurrent.CompletableFuture<
            com.mojang.brigadier.suggestion.Suggestions> suggestCategories(
            com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx,
            com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
        try {
            return SharedSuggestionProvider.suggest(RankQuestAPI.taxes().categories(), builder);
        } catch (RuntimeException e) {
            return builder.buildFuture();
        }
    }

    private static String describe(TaxPolicy policy) {
        if (!policy.enabled()) {
            return "§coff";
        }
        String value = switch (policy.mode()) {
            case FIXED -> "§ffixed " + PointAmount.format(policy.fixed());
            case PROGRESSIVE -> "§flũy tiến";
            case PERCENTAGE -> "§f" + policy.rate().stripTrailingZeros().toPlainString() + "%";
        };
        String limits = policy.minimumAmount().signum() > 0
                ? " §8[từ " + PointAmount.format(policy.minimumAmount()) + "]" : "";
        if (policy.minTax().signum() > 0 || policy.maxTax().signum() > 0) {
            limits += " §8[min " + policy.minTax().toPlainString() + ", max "
                    + policy.maxTax().toPlainString() + "]";
        }
        return value + " §7(" + policy.side().name().toLowerCase(java.util.Locale.ROOT)
                + (policy.perItem() ? ", theo món" : "") + ")" + limits;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        try {
            return RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(),
                    source.getEntity() == null);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String actor(CommandSourceStack source) {
        return source.getEntity() == null ? "console" : source.getTextName();
    }

    private static void audit(CommandSourceStack source, String action, String target, String result) {
        try {
            RankQuestAPI.database().audit(actor(source), action, target, "", result);
        } catch (RuntimeException ignored) {
            // audit khong duoc lam hong lenh
        }
    }

    /** Ten danh muc sau khi chuan hoa (chi de hien thi). */
    private static final class TaxCategoryName {
        private TaxCategoryName() {
        }

        static String normalized(String category) {
            return com.rankquest.api.tax.TaxCategory.normalize(category);
        }
    }
}
