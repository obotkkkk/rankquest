package com.rankquest.command;

import com.rankquest.api.tax.IncomeTaxRecord;
import com.rankquest.gui.CoreGui;
import com.rankquest.gui.CoreMenu;
import com.rankquest.tax.IncomeTaxService;
import com.rankquest.util.PointAmount;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * GUI {@code /thue}: moi o la MOT lan thu thue TNCN. Lore cua o hien ngay thu,
 * so thue va so du con lai sau khi thu.
 */
public final class TaxGui {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    private static final int ROWS = 6;
    private static final int CLOSE_SLOT = 49;
    private static final int INFO_SLOT = 4;

    private TaxGui() {
    }

    public static void open(ServerPlayer player, IncomeTaxService service, String playerName) {
        if (player == null || service == null) {
            return;
        }
        List<IncomeTaxRecord> records = service.history(playerName, 28);
        SimpleContainer inv = new SimpleContainer(ROWS * 9);
        CoreGui.fillPanes(inv);
        Map<Integer, CoreMenu.SlotAction> actions = CoreGui.actions();

        BigDecimal total = BigDecimal.ZERO;
        for (IncomeTaxRecord record : records) {
            total = total.add(record.finalTax());
        }
        Long nextDue = service.nextDueAt(playerName);
        int interval = service.periodMillis() > 0
                ? (int) (service.periodMillis() / 86_400_000L) : 3;
        inv.setItem(INFO_SLOT, CoreGui.button(Items.WRITABLE_BOOK, "§e§lTHUẾ THU NHẬP CÁ NHÂN",
                "§7Chu kỳ: §f" + interval + " ngày một lần",
                "§7Kỳ thu kế tiếp: §f"
                        + (nextDue == null ? "chưa xác định" : DATE.format(Instant.ofEpochMilli(nextDue))),
                "§7Biểu thuế: §f" + service.describeBrackets(),
                "",
                "§7Số lần đã thu: §f" + records.size(),
                "§7Tổng thuế đã nộp (gần đây): §c" + PointAmount.format(total) + " Point",
                "",
                "§8Thuế tính trên số dư Point khi bạn vào server,",
                "§8mỗi ô bên dưới là một lần thu."));

        int slot = 9;
        for (IncomeTaxRecord record : records) {
            if (slot >= 45) {
                break;
            }
            while (slot % 9 == 8) {
                slot++;
            }
            if (slot >= 45) {
                break;
            }
            inv.setItem(slot, CoreGui.button(Items.PAPER, "§eLần thu " + DATE.format(
                            Instant.ofEpochMilli(record.assessedAt())),
                    "§7Ngày thu: §f" + DATE.format(Instant.ofEpochMilli(record.assessedAt())),
                    "§7Kỳ thuế: §f" + DATE.format(Instant.ofEpochMilli(record.periodStart()))
                            + " §7→ §f" + DATE.format(Instant.ofEpochMilli(record.periodEnd())),
                    "§7Số dư tính thuế: §e" + PointAmount.format(record.baseBalance()) + " Point",
                    "§7Thuế gốc: §c" + PointAmount.format(record.originalTax()) + " Point",
                    record.reduction().signum() > 0
                            ? "§7Pet giảm: §a" + PointAmount.format(record.reduction()) + " Point"
                            : "§7Pet giảm: §8không",
                    "§7Thực nộp: §c" + PointAmount.format(record.finalTax()) + " Point",
                    "§7Còn lại sau thu: §e" + PointAmount.format(record.balanceAfter()) + " Point",
                    record.modifierSources().isEmpty() ? null
                            : "§8Nguồn giảm: " + String.join(", ", record.modifierSources())));
            slot++;
        }
        if (records.isEmpty()) {
            inv.setItem(22, CoreGui.button(Items.BARRIER, "§7Chưa có lần thu thuế nào",
                    "§7Bạn sẽ được thu vào lần vào server đầu tiên",
                    "§7sau khi đủ " + interval + " ngày kể từ lần ghi nhận."));
        }
        inv.setItem(CLOSE_SLOT, CoreGui.button(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));
        actions.put(CLOSE_SLOT, CoreGui.simple(ServerPlayer::closeContainer));

        CoreGui.open(player, inv, ROWS, actions, "§8§lTHUẾ THU NHẬP CÁ NHÂN");
    }
}
