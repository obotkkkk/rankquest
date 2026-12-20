package com.rankquest.vipshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import net.minecraft.core.component.DataComponents;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.gui.CoreMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GUI Shop VIP (mở từ ô Shop VIP trong /shopgui hoặc /vipshop).
 *
 * <p>Thanh toán bằng Point qua EconomyCoreApi (transaction idempotent, async trên
 * thread DB - không block server). Chống spam: 1 player chỉ được bấm mua khi giao
 * dịch trước đã xong; giao dịch thành công mới trao item (không nhân bản, không
 * tạo Point từ hư không - Point trừ TRƯỚC khi nhận hàng).</p>
 */
public final class VipShopGui {

    /** Items mỗi trang: 4 hàng x 7 = 28. */
    private static final int PAGE_SIZE = 28;
    /** Chặn spam mua: player đang chờ kết quả giao dịch. */
    private static final Map<UUID, Boolean> BUSY = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> PAGE = new ConcurrentHashMap<>();
    /** Số lần đã mua theo (player, itemId) - cho maxPurchase. */
    private static final Map<String, Integer> PURCHASED = new ConcurrentHashMap<>();

    private VipShopGui() {
    }

    public static void open(ServerPlayer player) {
        open(player, PAGE.getOrDefault(player.getUUID(), 0));
    }

    public static void open(ServerPlayer player, int page) {
        VipShopConfig cfg = VipShopConfig.get();
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 54; i++) {
            container.setItem(i, pane());
        }

        List<VipShopConfig.VipItem> items = cfg.items;
        int maxPage = Math.max(0, (items.size() - 1) / PAGE_SIZE);
        int safePage = Math.max(0, Math.min(page, maxPage));
        PAGE.put(player.getUUID(), safePage);

        int start = safePage * PAGE_SIZE;
        int end = Math.min(items.size(), start + PAGE_SIZE);
        int[] slots = guiSlots();
        for (int i = start; i < end; i++) {
            VipShopConfig.VipItem item = items.get(i);
            int slot = slots[i - start];
            container.setItem(slot, iconFor(player, item));
            final String itemId = item.id;
            actions.put(slot, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    buy(p, itemId);
                }
            });
        }

        // ===== Điều hướng =====
        if (safePage > 0) {
            container.setItem(45, button(Items.ARROW, "§e◀ Trang trước",
                    "§7Về trang §f" + safePage));
            actions.put(45, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    open(p, safePage - 1);
                }
            });
        } else {
            container.setItem(45, button(Items.GRAY_DYE, "§8(Đã là trang đầu)"));
        }
        container.setItem(49, button(Items.PAPER, "§d§lSHOP VIP",
                "§7Trang " + (safePage + 1) + "/" + (maxPage + 1),
                "§7Sản phẩm: §f" + items.size(),
                "§7Tiền: §ePoint §7(EconomyCoreApi)",
                "",
                "§eClick sản phẩm để MUA."));
        if (safePage < maxPage) {
            container.setItem(51, button(Items.ARROW, "§eTrang sau ▶",
                    "§7Tới trang §f" + (safePage + 2)));
            actions.put(51, (p, b, t) -> {
                if (t == ClickType.PICKUP) {
                    open(p, safePage + 1);
                }
            });
        } else {
            container.setItem(51, button(Items.GRAY_DYE, "§8(Hết trang)"));
        }
        container.setItem(53, button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(53, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                PAGE.remove(p.getUUID());
                p.closeContainer();
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 6, player.getUUID(), actions),
                Component.literal("§d§l✦ SHOP VIP ✦")));
    }

    /** Icon sản phẩm + giá + số lần mua còn lại. */
    private static ItemStack iconFor(ServerPlayer player, VipShopConfig.VipItem item) {
        ItemStack stack = VipShopItems.displayIcon(item);
        List<Component> lore = new ArrayList<>();
        int bought = PURCHASED.getOrDefault(key(player.getUUID(), item.id), 0);
        boolean limitReached = item.maxPurchase > 0 && bought >= item.maxPurchase;
        lore.add(Component.literal("§7Giá: §e" + item.price + " Point"));
        if (item.maxPurchase > 0) {
            lore.add(Component.literal("§7Giới hạn: §f" + bought + "/" + item.maxPurchase
                    + (limitReached ? " §c(đã đạt)" : "")));
        }
        lore.add(Component.literal(""));
        lore.add(Component.literal(limitReached ? "§cBạn đã mua đủ số lần cho phép."
                : "§eClick để MUA 1 chiếc."));
        var existing = stack.get(DataComponents.LORE);
        if (existing != null) {
            for (Component line : existing.lines()) {
                lore.add(0, line);
            }
        }
        stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(lore));
        return stack;
    }

    // ================= Mua hàng =================

    /** Mua theo id sản phẩm trong vipshop.json — dùng chung cho GUI + Shop VIP (VipRankShop). */
    public static void buyById(ServerPlayer player, String itemId) {
        buy(player, itemId);
    }

    private static void buy(ServerPlayer player, String itemId) {
        VipShopConfig cfg = VipShopConfig.get();
        VipShopConfig.VipItem item = cfg.itemById(itemId);
        if (item == null || !cfg.enabled) {
            player.sendSystemMessage(Component.literal("§cSản phẩm không tồn tại hoặc shop đang tắt."));
            return;
        }
        UUID id = player.getUUID();
        if (BUSY.containsKey(id)) {
            player.sendSystemMessage(Component.literal("§cĐang xử lý giao dịch trước - chờ chút nhé!"));
            return;
        }
        int bought = PURCHASED.getOrDefault(key(id, itemId), 0);
        if (item.maxPurchase > 0 && bought >= item.maxPurchase) {
            player.sendSystemMessage(Component.literal(
                    "§cBạn đã mua đủ " + item.maxPurchase + " lần cho sản phẩm này."));
            return;
        }
        BUSY.put(id, Boolean.TRUE);
        // Điểm đủ không? (bất đồng bộ - không block server thread)
        BigDecimal price = BigDecimal.valueOf(item.price);
        RankQuestAPI.economyService().getBalanceAsync(
                AccountRef.playerWallet(player.getName().getString()), balance -> {
                    if (balance == null || balance.compareTo(price) < 0) {
                        BUSY.remove(id);
                        player.sendSystemMessage(Component.literal(
                                "§cKhông đủ Point! Cần §e" + item.price + "§c, bạn có §e"
                                        + (balance == null ? "0" : balance.toPlainString()) + "§c."));
                        return;
                    }
                    executePurchase(player, id, itemId, item, price, bought);
                });
    }

    /** Giao dịch mua (sau khi đã chặn spam + kiểm số dư). */
    private static void executePurchase(ServerPlayer player, UUID id, String itemId,
                                        VipShopConfig.VipItem item, BigDecimal price, int bought) {
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(player.getName().getString()))
                .to(AccountRef.serverTreasury())
                .amount(price)
                .type(TransactionType.SHOP_BUY)
                .taxCategory("none")
                .reason("vipshop:" + itemId)
                .idempotencyKey("vipshop:" + id + ":" + itemId + ":" + System.nanoTime())
                .actor(player.getName().getString())
                .meta("module", "vipshop")
                .meta("item", itemId)
                .build();
        RankQuestAPI.transactions().executeAsync(request, (TransactionResult result) -> {
            try {
                if (!result.ok()) {
                    player.sendSystemMessage(Component.literal("§cMua thất bại: " + result.error()));
                    return;
                }
                // Thành công -> trao item + đếm số lần mua
                ItemStack stack = VipShopItems.deliverItem(item);
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
                PURCHASED.put(key(id, itemId), bought + 1);
                player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.6f, 1.3f);
                player.sendSystemMessage(Component.literal(
                        "§a✔ Đã mua §f" + VipShopItems.color(item.displayName)
                                + " §a- trừ §e" + item.price + " Point§a."));
                // Làm mới GUI để cập nhật số lần mua
                open(player, PAGE.getOrDefault(id, 0));
            } finally {
                BUSY.remove(id);
            }
        });
    }

    private static String key(UUID playerId, String itemId) {
        return playerId + ":" + itemId;
    }

    /** 28 slot sản phẩm: 4 hàng giữa, bỏ 2 cột ngoài cùng. */
    private static int[] guiSlots() {
        int[] out = new int[PAGE_SIZE];
        int n = 0;
        for (int row = 1; row <= 4; row++) {
            for (int col = 1; col <= 7; col++) {
                out[n++] = row * 9 + col;
            }
        }
        return out;
    }

    // ================= Helpers GUI (giống phong cách GpItems) =================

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
