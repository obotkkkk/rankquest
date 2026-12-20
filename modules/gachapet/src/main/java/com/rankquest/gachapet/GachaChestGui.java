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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
        // Nút QUAY x10 cho mỗi rương (hàng dưới): quay 10 lần cùng lúc, trao sau khi mở
        addX10Button(player, container, actions, 19, "1", "§f📦 Quay x10 - Thường");
        addX10Button(player, container, actions, 21, "2", "§a🎒 Quay x10 - Shulker");
        addX10Button(player, container, actions, 23, "3", "§d🟣 Quay x10 - Ender");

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
                buyAndOpen(p, chestNum, 1);
            }
        });
    }

    /** Nút QUAY x10: quay 10 lần cùng lúc cho 1 loại rương - thưởng trao sau khi mở xong. */
    private static void addX10Button(ServerPlayer player, SimpleContainer container,
                                     Map<Integer, CoreMenu.SlotAction> actions,
                                     int slot, String chestNum, String title) {
        GpConfig cfg = GpState.config();
        long price = GachaEngine.chestPrice(cfg, chestNum);
        long total = price * 10;
        Item icon = switch (chestNum) {
            case "2" -> Items.SHULKER_SHELL;
            case "3" -> Items.ENDER_EYE;
            default -> Items.CHEST_MINECART;
        };
        container.setItem(slot, GpItems.button(icon, title,
                "§7Giá cả 10 lượt: §e" + total + " Point",
                "§7Quay 10 lần MỘT LÚC - nhanh gọn!",
                "§7Kết quả nhận ngay khi rương mở xong."));
        actions.put(slot, (p, button, type) -> {
            if (type == ClickType.PICKUP) {
                buyAndOpen(p, chestNum, 10);
            }
        });
    }

    // ================= Mua + mở rương 3D =================

    public static void buyAndOpen(ServerPlayer player, String chestNum, int times) {
        if (GpChestAnimation.isPlaying(player.getUUID())) {
            player.sendSystemMessage(Component.literal("§cĐang mở rương, chờ xong nhé! (tự mở sau §e"
                    + (GpChestAnimation.lockRemainingMs(player.getUUID()) / 1000 + 1) + "s§c nếu kẹt)"));
            return;
        }
        // v3: đánh dấu NGAY từ lúc bấm (chống double-click mua 2 lần trong lúc chờ
        // transaction) - mọi đường thoát dưới đây đều phải clearPlaying.
        GpChestAnimation.markPlaying(player.getUUID());
        int count = Math.max(1, Math.min(10, times));
        GpConfig cfg = GpState.config();
        long price = GachaEngine.chestPrice(cfg, chestNum);
        long total = price * count;
        String buyer = player.getName().getString();

        // Trừ Point qua EconomyCoreApi (idempotent) - 1 transaction cho cả lượt x10
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(buyer))
                .to(AccountRef.serverTreasury())
                .amount(BigDecimal.valueOf(total))
                .type(TransactionType.AUCTION)
                .taxCategory("none")
                .reason("gacha-chest-" + chestNum + (count > 1 ? "-x" + count : ""))
                .idempotencyKey("gacha:" + player.getUUID() + ":" + count + ":"
                        + System.currentTimeMillis())
                .actor(buyer)
                .meta("module", "gachapet")
                .build();
        RankQuestAPI.transactions().executeAsync(request, (TransactionResult result) -> {
            if (!result.ok()) {
                GpChestAnimation.clearPlaying(player.getUUID()); // mở khoá - không kẹt lượt sau
                player.sendSystemMessage(Component.literal("§c" + result.error()));
                return;
            }
            player.sendSystemMessage(Component.literal(
                    "§aĐã trừ §e" + total + " Point §a- rương đang bay tới..."));
            // Quay hết kết quả NGAY (chốt trước animation - an toàn dữ liệu)
            List<GachaEngine.Roll> rollResults = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                rollResults.add(preRoll(cfg, chestNum));
            }
            // Đóng GUI để xem animation 3D
            player.closeContainer();
            ItemStack bestIcon = bestIconOf(rollResults);
            // Thưởng CHỈ trao SAU KHI quay xong (yêu cầu mới). Kết quả đã chốt trước đó
            // nên disconnect/restart giữa animation vẫn không mất: sự kiện disconnect
            // sẽ trao ngay phần đang chờ.
            // v3 FIX "chết cùng lúc nhận quà": resolve FRESH player theo UUID lúc trao;
            // player đang chết/respawn -> trả false, phần thưởng GIỮ LẠI trao khi respawn/join.
            java.util.UUID playerId = player.getUUID();
            GpChestAnimation.registerPendingDelivery(playerId, () -> {
                ServerPlayer now = GpChestAnimation.onlineAlive(playerId);
                if (now == null) {
                    return false; // offline / đang chết - thử lại khi respawn hoặc join
                }
                deliverBatch(now, rollResults);
                return true;
            });
            GpChestAnimation.play(player, chestKindOf(chestNum), bestIcon,
                    () -> player.sendSystemMessage(Component.literal(
                            "§a🏁 Đã mở xong! Phần thưởng đã vào túi.")));
        });
    }

    /** Chọn icon đẹp nhất cho animation: Key > Thẻ Point (nhiều nhất) > Quặng > Rỗng. */
    private static ItemStack bestIconOf(List<GachaEngine.Roll> rolls) {
        GachaEngine.Roll best = null;
        for (GachaEngine.Roll roll : rolls) {
            if (best == null || rankOf(roll) > rankOf(best)
                    || (rankOf(roll) == rankOf(best) && roll.points() > best.points())) {
                best = roll;
            }
        }
        return best == null ? new ItemStack(Items.BARRIER) : resultIcon(best);
    }

    private static int rankOf(GachaEngine.Roll roll) {
        return switch (roll.type()) {
            case KEY_PET -> switch (roll.rarity()) {
                case RARE -> 60;
                case UNCOMMON -> 50;
                default -> 40;
            };
            case POINT_CARD -> 30;
            case ORE -> 20;
            default -> 0;
        };
    }

    /** Trao cả l batch (1 hoặc 10 lượt) + tóm tắt gọn một dòng. */
    private static void deliverBatch(ServerPlayer player, List<GachaEngine.Roll> rolls) {
        int keys = 0;
        int cards = 0;
        long cardPoints = 0;
        int ores = 0;
        int empties = 0;
        for (GachaEngine.Roll roll : rolls) {
            deliverReward(player, roll);
            switch (roll.type()) {
                case KEY_PET -> keys++;
                case POINT_CARD -> {
                    cards++;
                    cardPoints += roll.points();
                }
                case ORE -> ores++;
                default -> empties++;
            }
        }
        if (rolls.size() == 1) {
            // Lượt đơn: message kết quả riêng như cũ
            player.sendSystemMessage(Component.literal(resultMessage(rolls.get(0))));
            return;
        }
        StringBuilder summary = new StringBuilder("§6🎲 KẾT QUẢ x").append(rolls.size()).append(": ");
        boolean first = true;
        if (keys > 0) {
            summary.append("§e🔑 Key ×").append(keys);
            first = false;
        }
        if (cards > 0) {
            if (!first) {
                summary.append("§6 · ");
            }
            summary.append("§b💎 Thẻ §f").append(cardPoints).append(" Point");
            first = false;
        }
        if (ores > 0) {
            if (!first) {
                summary.append("§6 · ");
            }
            summary.append("§f⛏ Quặng ×").append(ores);
            first = false;
        }
        if (empties > 0) {
            if (!first) {
                summary.append("§6 · ");
            }
            summary.append("§7Rỗng ×").append(empties);
        }
        player.sendSystemMessage(Component.literal(summary.toString()));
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

    /** Trao vật phẩm của 1 lượt (KHÔNG gửi message - message do deliverBatch/tóm tắt lo). */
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
