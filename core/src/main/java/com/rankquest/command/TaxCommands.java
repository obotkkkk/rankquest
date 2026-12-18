package com.rankquest.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.IncomeTaxRecord;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxHistoryRow;
import com.rankquest.api.tax.TaxPolicy;
import com.rankquest.api.tax.TaxStats;
import com.rankquest.tax.IncomeTaxService;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import com.rankquest.util.Suggest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lenh thue cho nguoi choi:
 * <ul>
 *   <li>{@code /thue} - mo GUI: moi o la mot lan thu TNCN (lore: ngay thu, so thue, con lai)</li>
 *   <li>{@code /thue info} - tom tat bang chu</li>
 *   <li>{@code /tax info} - thue da nop theo tung loai (admin: toan server)</li>
 *   <li>{@code /tax lichsu [so_dong]} - lich su thue gan day</li>
 * </ul>
 */
public final class TaxCommands {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    private TaxCommands() {
    }

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("thue")
                .executes(ctx -> openGui(ctx.getSource()))
                .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("lichsu")
                        .executes(ctx -> history(ctx.getSource(), 8))
                        .then(Commands.argument("lines", IntegerArgumentType.integer(1, 30))
                                .executes(ctx -> history(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "lines"))))));

        CommandRegistry.addPlayer(Commands.literal("tax")
                .executes(ctx -> stats(ctx.getSource(), 1))
                .then(Commands.literal("info").executes(ctx -> stats(ctx.getSource(), 1)))
                .then(Commands.literal("homnay").executes(ctx -> stats(ctx.getSource(), 1)))
                .then(Commands.literal("tuan").executes(ctx -> stats(ctx.getSource(), 7)))
                .then(Commands.literal("thang").executes(ctx -> stats(ctx.getSource(), 30)))
                .then(Commands.literal("lichsu")
                        .executes(ctx -> history(ctx.getSource(), 8))
                        .then(Commands.argument("lines", IntegerArgumentType.integer(1, 30))
                                .executes(ctx -> history(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "lines"))))));
    }

    // ---------------- /thue ----------------

    private static int openGui(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) {
            Message.line(source, "§cChỉ người chơi dùng được /thue.");
            return 0;
        }
        if (!RankQuestAPI.isServiceReady() || RankQuestAPI.incomeTax() == null) {
            Message.line(source, "§cHệ thống thuế chưa sẵn sàng.");
            return 0;
        }
        TaxGui.open(player, RankQuestAPI.incomeTax(), player.getName().getString());
        return 1;
    }

    private static int info(CommandSourceStack source) {
        String name = source.getTextName();
        IncomeTaxService service = RankQuestAPI.isServiceReady() ? RankQuestAPI.incomeTax() : null;
        TaxPolicy policy = RankQuestAPI.taxes().policy(TaxCategory.INCOME_TAX);
        Map<String, Object> info = service == null ? Map.of() : service.info();
        Message.line(source, "§8§m                                                 ");
        Message.line(source, "§6§lTHUẾ THU NHẬP CÁ NHÂN");
        Message.line(source, "§7Bật: " + (policy.enabled() ? "§aCó" : "§cKhông")
                + "§7 · Chu kỳ: §f" + info.getOrDefault("intervalDays", 3) + " ngày/lần");
        Message.line(source, "§7Biểu thuế lũy tiến: §f" + info.getOrDefault("brackets",
                "đến 500.000: 0% | đến 1.000.000: 5% | đến 2.500.000: 12% | trên: 18%"));
        Message.line(source, "§7Mức tối thiểu phải chịu thuế: §e"
                + info.getOrDefault("minimum", "500.000") + " Point");
        Long next = service == null ? null : service.nextDueAt(name);
        Message.line(source, "§7Kỳ thu kế tiếp: §f"
                + (next == null ? "sau khi bạn chơi đủ một chu kỳ"
                : DATE.format(Instant.ofEpochMilli(next))));
        if (service != null) {
            Message.line(source, "§7Tổng thuế TNCN đã nộp: §c"
                    + PointAmount.format(service.totalCollected(name)) + " Point");
        }
        Message.line(source, "§8Xem chi tiết từng lần thu: §f/thue");
        Message.line(source, "§8§m                                                 ");
        return 1;
    }

    // ---------------- /tax ----------------

    private static int stats(CommandSourceStack source, int days) {
        boolean console = source.getEntity() == null;
        boolean admin = RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console);
        String scope = admin ? null : source.getTextName();
        TaxStats stats = RankQuestAPI.taxes().stats(scope, days);
        Message.line(source, "§8§m                                                 ");
        Message.line(source, "§6§lTHÔNG TIN THUẾ §7(" + days + " ngày"
                + (scope == null ? ", toàn server" : "") + ")");
        for (String category : displayCategories()) {
            BigDecimal value = stats.category(category);
            if (value.signum() <= 0) {
                continue;
            }
            Message.line(source, "§7" + label(category) + ": §c" + PointAmount.format(value)
                    + " Point");
        }
        if (stats.entries() == 0) {
            Message.line(source, "§7Chưa có khoản thuế nào trong khoảng thời gian này.");
        }
        Message.line(source, "§7Tổng thuế gốc: §f" + PointAmount.format(stats.originalTax()));
        Message.line(source, "§7Pet đã giúp giảm: §a" + PointAmount.format(stats.reduction()));
        Message.line(source, "§7Tổng thuế thực nộp: §c" + PointAmount.format(stats.finalTax()));
        Message.line(source, "§7Chuyển vào ServerBank: §e" + PointAmount.format(stats.serverBank()));
        Message.line(source, "§7Đã burn: §8" + PointAmount.format(stats.burn()));
        Message.line(source, "§8Chi tiết từng lần: /tax lichsu (TNCN: /thue)");
        Message.line(source, "§8§m                                                 ");
        return 1;
    }

    private static int history(CommandSourceStack source, int lines) {
        boolean console = source.getEntity() == null;
        boolean admin = RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console);
        String scope = admin ? null : source.getTextName();
        List<TaxHistoryRow> rows = RankQuestAPI.taxes().recentTaxes(scope, lines);
        Message.line(source, "§6§lLỊCH SỬ THUẾ §7(" + rows.size() + " dòng gần nhất"
                + (scope == null ? ", toàn server" : "") + ")");
        if (rows.isEmpty()) {
            Message.line(source, "§7Chưa có khoản thuế nào.");
        }
        long now = System.currentTimeMillis();
        IncomeTaxService service = RankQuestAPI.isServiceReady() ? RankQuestAPI.incomeTax() : null;
        for (TaxHistoryRow row : rows) {
            String when = DATE.format(Instant.ofEpochMilli(row.createdAt()));
            StringBuilder line = new StringBuilder("§7").append(when).append(" §8· §f")
                    .append(label(row.category())).append(" §8· §c")
                    .append(PointAmount.format(row.finalTax())).append(" Point");
            if (row.reduction().signum() > 0) {
                line.append(" §8(pet giảm §a")
                        .append(PointAmount.format(row.reduction())).append("§8)");
            }
            line.append(" §8[").append(row.incomeSource()).append(']');
            Message.line(source, line.toString());
        }
        if (service != null) {
            Message.line(source, "§8Thuế TNCN định kỳ xem chi tiết bằng /thue.");
        }
        return 1;
    }

    private static List<String> displayCategories() {
        return List.of(TaxCategory.INCOME_TAX, TaxCategory.SHOP_BUY_TAX,
                TaxCategory.SHOP_SELL_TAX, TaxCategory.TX_TAX, TaxCategory.LOTTERY_TAX,
                TaxCategory.TRANSFER_TAX, TaxCategory.BANK_TRANSFER_TAX);
    }

    /** Nhan tieng Viet cho tung danh muc thue. */
    public static String label(String category) {
        return switch (TaxCategory.normalize(category)) {
            case TaxCategory.INCOME_TAX -> "Thuế TNCN";
            case TaxCategory.SHOP_BUY_TAX -> "Thuế Shop (mua)";
            case TaxCategory.SHOP_SELL_TAX -> "Thuế Shop (bán)";
            case TaxCategory.TX_TAX -> "Thuế Tài Xỉu";
            case TaxCategory.LOTTERY_TAX -> "Thuế vé số";
            case TaxCategory.TRANSFER_TAX -> "Thuế /pay";
            case TaxCategory.BANK_TRANSFER_TAX -> "Thuế chuyển khoản";
            case TaxCategory.WEALTH_TAX -> "Thuế tài sản";
            case TaxCategory.PLAYER_TRADE_TAX -> "Thuế giao dịch";
            case TaxCategory.REWARD_TAX -> "Thuế thưởng";
            case TaxCategory.AUCTION_FEE -> "Phí đấu giá";
            default -> category;
        };
    }

    /** Danh sach nguon thu nhap goi y cho tab-complete. */
    public static List<String> incomeSources() {
        return List.of(IncomeSource.TX_WIN, IncomeSource.QUEST_REWARD, IncomeSource.TOP_REWARD,
                IncomeSource.LOTTERY_WIN, IncomeSource.DUEL_WIN, IncomeSource.SHOP_SELL,
                IncomeSource.PLAYER_PAY, IncomeSource.PERIODIC_INCOME_TAX);
    }

    static Map<String, String> labels() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String category : RankQuestAPI.taxes().categories()) {
            out.put(category, label(category));
        }
        return out;
    }

    /** Tien ich: ten hien thi cua mot lan thu TNCN. */
    public static String describe(IncomeTaxRecord record) {
        return NameKey.of(record.playerName()) + " · " + DATE.format(
                Instant.ofEpochMilli(record.assessedAt())) + " · "
                + PointAmount.format(record.finalTax()) + " Point";
    }
}
