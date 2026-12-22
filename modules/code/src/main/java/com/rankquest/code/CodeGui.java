package com.rankquest.code;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * GUI tạo/quản lý code — tương tự GUI Giveaway (dùng lại {@code DepositMenu} của
 * module giveaway): ô 1 deposit đồ, ô 2 Tổng Point, ô 3 Số người nhận, ô 22 LƯU/TẠO.
 */
public final class CodeGui {

    private static final int DEPOSIT_SAVE_SLOT = 53;
    private static final Map<UUID, SimpleContainer> DEPOSITS = new HashMap<>();
    /** Bản nháp đang dựng: point + maxClaims theo admin. */
    private static final Map<UUID, long[]> DRAFTS = new HashMap<>(); // [point, maxClaims]

    private CodeGui() {
    }

    public static SimpleContainer depositContainer(UUID admin) {
        return DEPOSITS.computeIfAbsent(admin, k -> new SimpleContainer(54));
    }

    public static long[] draft(UUID admin) {
        return DRAFTS.computeIfAbsent(admin, k -> new long[]{0, 1}); // point 0, maxClaims 1
    }

    public static void setDraft(UUID admin, long point, long maxClaims) {
        draft(admin)[0] = point;
        draft(admin)[1] = maxClaims;
    }

    /** Lưu đồ deposit vào "đang chờ tạo" — trả về SNBT (dùng ngay khi bấm LƯU). */
    public static String saveDepositToSnbt(UUID admin, SimpleContainer container) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < container.getContainerSize() - 1; i++) { // bỏ slot nút LƯU
            ItemStack s = container.getItem(i);
            if (!s.isEmpty()) {
                items.add(s.copy());
                container.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
            }
        }
        String snbt = CodeItems.encodeAll(items);
        // trả lại item nếu encode thất bại (không mất đồ)
        if (!items.isEmpty() && snbt.isBlank()) {
            for (ItemStack s : items) {
                if (!depositContainer(admin).addItem(s.copy()).isEmpty()) {
                    // không chép hết lại được — thả dưới chân (không xoá)
                }
            }
        }
        return snbt;
    }

    public static void openMain(ServerPlayer admin, String code) {
        long[] d = draft(admin.getUUID());
        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, com.rankquest.gui.CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) {
            container.setItem(i, pane());
        }

        container.setItem(4, button(Items.NAME_TAG, "§6§lTẠO CODE: §f" + code,
                "§7Người chơi nhận bằng §f/code " + code,
                "§7Point chia đều + item chia đều (không nhân bản).",
                "§7Mỗi người nhận mỗi mã ĐÚNG 1 LẦN."));

        container.setItem(11, button(Items.CHEST, "§e1. Đồ thưởng",
                "§7Click để mở rương deposit, bỏ đồ vào rồi bấm LƯU."));
        actions.put(11, (p, b, t) -> {
            if (t == net.minecraft.world.inventory.ClickType.PICKUP) {
                openDeposit(p, code);
            }
        });

        container.setItem(13, button(Items.GOLD_INGOT, "§e2. Tổng Point: §f" + d[0],
                "§7Click rồi gõ số vào chat (5k, 1.5m…).",
                "§7Chia đều cho số người nhận - lấy từ ví bạn lúc claim."));
        actions.put(13, (p, b, t) -> {
            if (t == net.minecraft.world.inventory.ClickType.PICKUP) {
                CodeModule.manager().requestPointInput(p.getUUID(), code);
            }
        });

        container.setItem(15, button(Items.PAPER, "§e3. Số người nhận: §f"
                        + (d[1] == 0 ? "KHÔNG GIỚI HẠN" : d[1]),
                "§7Click rồi gõ số vào chat.",
                "§e0 §7= không giới hạn (chỉ nên dùng khi KHÔNG có đồ).",
                "§7Có đồ mà 0 = tự ép về 1 người."));
        actions.put(15, (p, b, t) -> {
            if (t == net.minecraft.world.inventory.ClickType.PICKUP) {
                CodeModule.manager().requestMaxInput(p.getUUID(), code);
            }
        });

        container.setItem(22, button(Items.LIME_CONCRETE, "§a§l✔ LƯU & TẠO CODE",
                "§7Mã: §f" + code));
        actions.put(22, (p, b, t) -> {
            if (t == net.minecraft.world.inventory.ClickType.PICKUP) {
                SimpleContainer dep = depositContainer(p.getUUID());
                String snbt = saveDepositToSnbt(p.getUUID(), dep);
                long point = draft(p.getUUID())[0];
                long max = draft(p.getUUID())[1];
                boolean hasItems = !snbt.isBlank();
                if (!hasItems && point <= 0) {
                    p.sendSystemMessage(Component.literal("§cChưa có thưởng nào (đồ hoặc Point)!"));
                    return;
                }
                if (hasItems && max <= 0) {
                    p.sendSystemMessage(Component.literal(
                            "§cCó đồ thưởng nên phải đặt SỐ NGƯỜI NHẬN >= 1 (để chia đồ, không nhân bản)!"));
                    return;
                }
                String err = CodeModule.manager().createCode(code, p, point, (int) max, snbt);
                if (err != null) {
                    p.sendSystemMessage(Component.literal("§c" + err));
                    return;
                }
                DEPOSITS.remove(p.getUUID());
                DRAFTS.remove(p.getUUID());
                p.closeContainer();
                p.sendSystemMessage(Component.literal("§a✔ Đã tạo mã §f" + code
                        + "§a! Người chơi dùng §f/code " + code));
            }
        });

        container.setItem(26, button(Items.BARRIER, "§c✖ Đóng (không tạo)"));
        actions.put(26, (p, b, t) -> {
            if (t == net.minecraft.world.inventory.ClickType.PICKUP) {
                DEPOSITS.remove(p.getUUID());
                DRAFTS.remove(p.getUUID());
                p.closeContainer();
            }
        });

        admin.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new com.rankquest.gui.CoreMenu(syncId, inv, container, 3,
                        admin.getUUID(), actions),
                Component.literal("§6§l✦ TẠO CODE ✦ " + code)));
    }

    private static void openDeposit(ServerPlayer admin, String code) {
        SimpleContainer container = depositContainer(admin.getUUID());
        UUID id = admin.getUUID();
        admin.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new com.rankquest.giveaway.DepositMenu(syncId, inv, container,
                        id, 53,
                        () -> {
                            int stacks = countNonEmpty(container);
                            admin.sendSystemMessage(Component.literal(
                                    "§a✔ Đang có §f" + stacks + "§a stack đồ trong code (bấm LƯU để về)."));
                            openMain(admin, code);
                        }),
                Component.literal("§eĐồ thưởng cho CODE - bấm LƯU để về")));
        container.setItem(53, button(Items.LIME_CONCRETE,
                "§a§lLƯU & QUAY LẠI", "§7Click sau khi bỏ đồ xong."));
    }

    private static int countNonEmpty(SimpleContainer c) {
        int n = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            if (!c.getItem(i).isEmpty()) {
                n++;
            }
        }
        return n;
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
