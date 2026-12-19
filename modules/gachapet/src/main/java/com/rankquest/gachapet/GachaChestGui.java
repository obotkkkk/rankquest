package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.gui.CoreMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * GUI /gacha: 3 rương — Rương Thường (CHEST) / Rương Shulker (SHULKER_BOX) / Rương Ender (ENDER_CHEST).
 * Mua xong → đóng GUI → **animation rương 3D bay + mở trước mặt** (GpChestAnimation) → trao thưởng.
 */
public final class GachaChestGui {

    private GachaChestGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();

        for (int i = 0; i < 54; i++) {
            container.setItem(i, GpItems.pane());
        }
        container.setItem(4, GpItems.button(Items.NETHER_STAR, "§6🎲 Gacha Pet",
                "§7Chọn 1 trong 3 rương — rương mở ngay trước mặt bạn!",
                "§7Thưởng: §eKey Pet §7/ §bThẻ Point §7/ §fQuặng & Item"));

        addChestButton(player, container, actions, 10, "1", "§f📦 Rương Thường", Items.CHEST);
        addChestButton(player, container, actions, 12, "2", "§a🎒 Rương Shulker", Items.SHULKER_BOX);
        addChestButton(player, container, actions, 14, "3", "§d🟣 Rương Ender", Items.ENDER_CHEST);

        // Hàng dưới: tỷ lệ tóm tắt (Key thống nhất 3 rương; phần còn lại giữ tương quan cũ)
        GpConfig cfg = GpState.config();
        container.setItem(28, GpItems.button(Items.NETHER_STAR, "§e🔑 Key Pet",
                String.format("§7Thường §f%.0f%%§7 · Trung Bình §f%.0f%%§7 · Thượng Cổ §f%.0f%%§7 (tổng §e%.0f%%§7)",
                        cfg.keyCommonPercent, cfg.keyUncommonPercent, cfg.keyRarePercent,
                        GachaEngine.keyChancePercent(cfg))));
        container.setItem(30, GpItems.button(Items.SUNFLOWER, "§b💎 Thẻ Point",
                "§7Thường: §f" + pct("1", 1) + "§7 · Shulker: §f" + pct("2", 1)
                        + "§7 · Ender: §f" + pct("3", 1)));
        container.setItem(32, GpItems.button(Items.RAW_IRON, "§f⛏ Quặng & Item",
                "§7Thường: §f" + pct("1", 2) + "§7 · Shulker: §f" + pct("2", 2)
                        + "§7 · Ender: §f" + pct("3", 2)));
        container.setItem(34, GpItems.button(Items.BARRIER, "§7Rỗng",
                "§7Thường: §f" + pct("1", 3) + "§7 · Shulker: §f" + pct("2", 3)
                        + "§7 · Ender: §f" + pct("3", 3)));

        container.setItem(53, GpItems.button(Items.BARRIER, "§c✖ Đóng"));
        actions.put(53, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                p.closeContainer();
            }
        });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 6, player.getUUID(), actions),
                Component.literal("§6🎲 Gacha Pet")));
    }

    /** Phần trăm hiển thị: index 0 = Key (thống nhất), 1..3 = phần 88% theo trọng số tương đối. */
    private static String pct(String chestNum, int index) {
        GpConfig cfg = GpState.config();
        if (index == 0) {
            return String.format("%.0f%%", GachaEngine.keyChancePercent(cfg));
        }
        int[] w = GachaEngine.weightsFor(cfg, chestNum);
        int nonKey = Math.max(0, w[1]) + Math.max(0, w[2]) + Math.max(0, w[3]);
        if (nonKey <= 0) {
            return "0%";
        }
        // Chuẩn hoá phần không-Key về 88% tổng
        return String.format("%.1f%%", 88.0 * w[index] / nonKey);
    }

    private static void addChestButton(ServerPlayer player, SimpleContainer container,
                                       Map<Integer, CoreMenu.SlotAction> actions,
                                       int slot, String chestNum, String title, Item item) {
        long price = GachaEngine.chestPrice(GpState.config(), chestNum);
        String keyNote = "§7Key: §f" + pct(chestNum, 0) + "§7 · Bậc Key nhưnh nhất 3 rương";
        container.setItem(slot, GpItems.button(item, title,
                "§7Giá: §e" + price + " Point",
                "§7Key Pet: §f" + pct(chestNum, 0) + " §7· Thẻ Point: §f" + pct(chestNum, 1),
                keyNote,
                "§aClick để mua + mở rương!"));
        actions.put(slot, (p, button, type) -> {
            if (type == ClickType.PICKUP) {
                buyAndOpen(p, chestNum);
            }
        });
    }

    // ================= Mua + mở rương 3D =================

    public static void buyAndOpen(ServerPlayer player, String chestNum) {
        if (GpChestAnimation.isPlaying(player.getUUID())) {
            player.sendSystemMessage(Component.literal("§cĐang mở rương, chờ xong nhé!"));
            return;
        }
        GpConfig cfg = GpState.config();
        long price = GachaEngine.chestPrice(cfg, chestNum);
        String buyer = player.getName().getString();

        // Trừ Point qua EconomyCoreApi (idempotent)
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(buyer))
                .to(AccountRef.serverTreasury())
                .amount(BigDecimal.valueOf(price))
                .type(TransactionType.AUCTION)
                .taxCategory("none")
                .reason("gacha-chest-" + chestNum)
                .idempotencyKey("gacha:" + player.getUUID() + ":" + System.currentTimeMillis())
                .actor(buyer)
                .meta("module", "gachapet")
                .build();
        RankQuestAPI.transactions().executeAsync(request, (TransactionResult result) -> {
            if (!result.ok()) {
                player.sendSystemMessage(Component.literal("§c" + result.error()));
                return;
            }
            player.sendSystemMessage(Component.literal(
                    "§aĐã trừ §e" + price + " Point §a- rương đang bay tới..."));
            GachaEngine.Roll roll = preRoll(cfg, chestNum);
            // Phần thưởng trao NGAY (đúng một lần) - animation chỉ là hình ảnh nên
            // disconnect/chết/restart giữa animation không mất thưởng, không nhân đôi.
            deliverReward(player, roll);
            // Đóng GUI để xem animation 3D
            player.closeContainer();
            GpChestAnimation.play(player, chestKindOf(chestNum), resultIcon(roll),
                    () -> player.sendSystemMessage(Component.literal(resultMessage(roll))));
        });
    }

    /** Loại rương hiển thị theo rương mua: 1=Chest, 2=Shulker, 3=Ender Chest. */
    private static GpChestAnimation.ChestKind chestKindOf(String chestNum) {
        return switch (chestNum) {
            case "2" -> GpChestAnimation.ChestKind.SHULKER;
            case "3" -> GpChestAnimation.ChestKind.ENDER;
            default -> GpChestAnimation.ChestKind.CHEST;
        };
    }

    private static GachaEngine.Roll preRoll(GpConfig cfg, String chestNum) {
        // Mô hình v2: Key 5/4/3% thống nhất; 88% còn lại giữ tương quan ThẻPoint/Quặng/Rỗng cũ
        GachaEngine.RewardType type = GachaEngine.rollOutcomeType(cfg, chestNum);
        return switch (type) {
            case KEY_PET -> new GachaEngine.Roll(type, GachaEngine.rollKeyRarity(cfg), 0, null, 0);
            case POINT_CARD -> new GachaEngine.Roll(type, null, GachaEngine.rollPointCard(cfg, chestNum), null, 0);
            case ORE -> GachaEngine.rollOre(cfg);
            default -> new GachaEngine.Roll(type, null, 0, null, 0);
        };
    }

    private static ItemStack resultIcon(GachaEngine.Roll roll) {
        return switch (roll.type()) {
            case KEY_PET -> GpItems.petKey(roll.rarity());
            case POINT_CARD -> GpItems.pointCard(roll.points());
            case ORE -> oreIcon(roll.oreItem(), roll.oreCount());
            default -> new ItemStack(Items.BARRIER);
        };
    }

    private static ItemStack oreIcon(String oreId, int count) {
        try {
            var id = net.minecraft.resources.Identifier.parse(oreId);
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            ItemStack stack = new ItemStack(item, Math.max(1, Math.min(64, count)));
            stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    Component.literal("§f⛏ x" + count).withStyle(s -> s.withItalic(false)));
            return stack;
        } catch (Exception e) {
            return new ItemStack(Items.RAW_IRON, Math.max(1, Math.min(64, count)));
        }
    }

    private static String resultMessage(GachaEngine.Roll roll) {
        return switch (roll.type()) {
            case KEY_PET -> "§e🔑 Trúng Key Pet " + roll.rarity().displayName() + "§e! Chuột phải để quay pet.";
            case POINT_CARD -> "§b💎 Trúng Thẻ Point §f" + roll.points() + " Point§b! Chuột phải để nhận.";
            case ORE -> "§f⛏ Trúng " + roll.oreCount() + "x quặng!";
            default -> "§7Lần này hụt rồi... thử lại nhé!";
        };
    }

    // ================= Trao thưởng =================

    private static void deliverReward(ServerPlayer player, GachaEngine.Roll roll) {
        switch (roll.type()) {
            case KEY_PET -> {
                ItemStack key = GpItems.petKey(roll.rarity());
                if (!player.getInventory().add(key)) {
                    player.drop(key, false);
                }
            }
            case POINT_CARD -> {
                ItemStack card = GpItems.pointCard(roll.points());
                if (!player.getInventory().add(card)) {
                    player.drop(card, false);
                }
            }
            case ORE -> {
                try {
                    var id = net.minecraft.resources.Identifier.parse(roll.oreItem());
                    var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
                    ItemStack stack = new ItemStack(item, roll.oreCount());
                    if (!player.getInventory().add(stack)) {
                        player.drop(stack, false);
                    }
                } catch (Exception e) {
                    player.sendSystemMessage(Component.literal("§7(Quặng lỗi id: " + roll.oreItem() + ")"));
                }
            }
            case EMPTY -> {
            }
        }
    }
}
