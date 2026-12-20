package com.rankquest.giveaway;

import com.rankquest.gui.CoreMenu;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * GUI giveaway (admin):
 * <ul>
 *   <li>Ô 1 — Đồ thưởng: mở GUI deposit (rương 54 ô) bỏ đồ vào, bấm LƯU = về GUI chính.</li>
 *   <li>Ô 2 — Tổng Point thưởng (mặc định 0): click → gõ số vào chat.</li>
 *   <li>Ô 3 — Số người nhận (mặc định 0 = TẤT CẢ người tham gia): click → gõ số vào chat.</li>
 *   <li>Ô 4 — Thời gian tham gia (giây): click → gõ số vào chat.</li>
 *   <li>Ô 5 — PHÁT QUÀ: broadcast + mở cửa tham gia, hết giờ tự random phát.</li>
 * </ul>
 */
public final class GiveawayGui {

    private static final int DEPOSIT_SAVE_SLOT = 53;

    private GiveawayGui() {
    }

    public static void openMain(ServerPlayer admin) {
        GiveawayManager mgr = GiveawayModule.manager();
        GiveawayManager.Draft d = mgr.draft(admin.getUUID());
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, pane());
        }

        // Ô 1: đồ thưởng -> GUI deposit
        container.setItem(10, button(Items.CHEST, "§e1. Đồ thưởng §7(" + d.items.size() + " stack)",
                "§7Click để mở rương deposit.",
                "§7Bỏ đồ vào rồi bấm §aLƯU §7để quay lại đây.",
                "§7Item sẽ chia đều cho người nhận (không nhân bản)."));
        actions.put(10, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                openDeposit(p);
            }
        });

        // Ô 2: Point thưởng (chat input)
        container.setItem(12, button(Items.GOLD_INGOT, "§e2. Tổng Point: §f" + d.point,
                "§7Click rồi gõ số vào chat.",
                "§7Chia đều cho người nhận - lấy từ ví của bạn lúc phát."));
        actions.put(12, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                mgr.requestInput(p, GiveawayManager.InputMode.POINT);
            }
        });

        // Ô 3: số người nhận
        container.setItem(14, button(Items.PAPER, "§e3. Số người nhận: §f"
                        + (d.winnerCount == 0 ? "TẤT CẢ" : d.winnerCount),
                "§7Click rồi gõ số vào chat.",
                "§e0 §7= tất cả người tham gia đều nhận.",
                "§7>0 §7= random đúng N người trong người tham gia."));
        actions.put(14, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                mgr.requestInput(p, GiveawayManager.InputMode.WINNERS);
            }
        });

        // Ô 4: thời gian
        container.setItem(16, button(Items.CLOCK, "§e4. Thời gian: §f" + d.durationSec + "s",
                "§7Click rồi gõ số giây vào chat (10-86400).",
                "§7Hết giờ hệ thống tự random phát thưởng."));
        actions.put(16, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                mgr.requestInput(p, GiveawayManager.InputMode.DURATION);
            }
        });

        // Ô 5: PHÁT
        String error = null;
        if (d.items.isEmpty() && d.point <= 0) {
            error = "§cChưa có thưởng!";
        }
        var active = mgr.active();
        if (active != null && System.currentTimeMillis() < active.deadlineMs) {
            error = "§cĐang có giveaway chạy!";
        }
        List<String> lore = new ArrayList<>();
        lore.add("§7Broadcast toàn server + mở cửa §f/giveaway join§7.");
        lore.add("§7Hết giờ: random " + (d.winnerCount == 0 ? "TẤT CẢ người tham gia"
                : d.winnerCount + " người") + " rồi phát.");
        if (error != null) {
            lore.add(error);
        }
        lore.add(0, "§a§l5. PHÁT QUÀ ▶");
        container.setItem(22, button(error == null
                        ? Items.LIME_CONCRETE : Items.RED_CONCRETE,
                lore.toArray(new String[0])));
        if (error == null) {
            actions.put(22, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    String err = mgr.start(p);
                    if (err != null) {
                        p.sendSystemMessage(Component.literal("§c" + err));
                        openMain(p);
                    } else {
                        p.closeContainer();
                    }
                }
            });
        }

        container.setItem(26, button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(26, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
            }
        });

        admin.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 3, admin.getUUID(), actions),
                Component.literal("§6§l✦ GIVEAWAY ✦")));
    }

    /** GUI deposit 54 ô — đồ được cache theo admin, bấm LƯU để quay lại GUI chính. */
    public static void openDeposit(ServerPlayer admin) {
        GiveawayManager mgr = GiveawayModule.manager();
        SimpleContainer container = mgr.depositContainer(admin.getUUID());
        UUID id = admin.getUUID();
        admin.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new DepositMenu(syncId, inv, container, id, DEPOSIT_SAVE_SLOT,
                        () -> {
                            int added = mgr.saveDeposit(id, container);
                            admin.sendSystemMessage(Component.literal(
                                    "§a✔ Đã lưu §f" + added + "§a stack vào phần thưởng."));
                            openMain(admin);
                        }),
                Component.literal("§eĐồ thưởng - đặt vào rồi bấm LƯU")));
        // Đặt nút LƯU vào slot 53
        container.setItem(DEPOSIT_SAVE_SLOT, button(Items.LIME_CONCRETE,
                "§a§lLƯU & QUAY LẠI", "§7Click sau khi bỏ đồ xong."));
    }

    // ================= helpers =================

    private static ItemStack pane() {
        return button(Items.GRAY_STAINED_GLASS_PANE, "§r");
    }

    private static ItemStack button(Item item, String... lore) {
        ItemStack stack = new ItemStack(item);
        if (lore.length > 0) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(lore[0])
                    .withStyle(s -> s.withItalic(false)));
        }
        if (lore.length > 1) {
            List<Component> lines = new ArrayList<>();
            for (int i = 1; i < lore.length; i++) {
                lines.add(Component.literal(lore[i]));
            }
            stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lines));
        }
        return stack;
    }
}
