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
import java.util.UUID;

/**
 * GUI /gacha: chọn 1 trong 3 rương, hiệu ứng nòng quay CS:GO ở hàng giữa rồi trả thưởng.
 *
 * <pre>
 * Row 0-1   : pane + tiêu đề
 * Row 2     : [Rương 1] [Rương 2] [Rương 3]  (slot 10, 12, 14)
 * Row 3-4   : nòng quay 9 ô (slots 18-26, 27-35) - marker chạy ngang, chậm dần
 * Row 5     : pane
 * </pre>
 */
public final class GachaChestGui {

    private static final Map<UUID, Boolean> SPINNING = new HashMap<>();

    /** Dọn trạng thái spin (player out giữa lúc quay - tránh chặn lượt sau). */
    public static void clearSpin(UUID playerId) {
        SPINNING.remove(playerId);
    }

    private GachaChestGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();

        for (int i = 0; i < 54; i++) {
            container.setItem(i, GpItems.pane());
        }
        container.setItem(4, GpItems.button(Items.NETHER_STAR, "§6🎲 Gacha Pet",
                "§7Chọn 1 trong 3 rương để quay",
                "§7Thưởng: §eKey Pet §7/ §bThẻ Point §7/ §fQuặng"));

        addChestButton(player, container, actions, 10, "1", "§fRương 1 – Thường", Items.CHEST);
        addChestButton(player, container, actions, 12, "2", "§bRương 2 – Trung Bình", Items.ENDER_CHEST);
        addChestButton(player, container, actions, 14, "3", "§dRương 3 – Thượng Cổ", Items.ENDER_CHEST);

        // Nòng quay: hàng 3 (slots 18-26)
        for (int i = 18; i <= 26; i++) {
            container.setItem(i, GpItems.pane());
        }
        container.setItem(22, GpItems.button(Items.HOPPER, "§e⬇ Kết quả rơi xuống đây ⬇"));

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, inv, ctx) -> new CoreMenu(syncId, inv, container, 6, player.getUUID(), actions),
                Component.literal("§6🎲 Gacha Pet")));
    }

    private static void addChestButton(ServerPlayer player, SimpleContainer container,
                                       Map<Integer, CoreMenu.SlotAction> actions,
                                       int slot, String chestNum, String title, Item item) {
        long price = GachaEngine.chestPrice(GpState.config(), chestNum);
        container.setItem(slot, GpItems.button(item, title,
                "§7Giá: §e" + price + " Point",
                "§7Tỷ lệ Key: §f" + keyPercent(chestNum) + "%",
                "§aClick để mua + quay"));
        actions.put(slot, (p, button, type) -> {
            if (type == ClickType.PICKUP) {
                buyAndSpin(p, chestNum);
            }
        });
    }

    private static String keyPercent(String chestNum) {
        int[] w = GachaEngine.weightsFor(GpState.config(), chestNum);
        int total = w[0] + w[1] + w[2] + w[3];
        return total <= 0 ? "0" : String.format("%.0f", 100.0 * w[0] / total);
    }

    // ================= Mua + quay =================

    public static void buyAndSpin(ServerPlayer player, String chestNum) {
        if (SPINNING.containsKey(player.getUUID())) {
            player.sendSystemMessage(Component.literal("§cĐang quay, chờ xong nhé!"));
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
                    "§aĐã trừ §e" + price + " Point §a- đang quay..."));
            GachaEngine.Roll roll = preRoll(cfg, chestNum);
            SPINNING.put(player.getUUID(), true);
            spinAnimation(player, roll, 0);
        });
    }

    private static GachaEngine.Roll preRoll(GpConfig cfg, String chestNum) {
        GachaEngine.RewardType type = GachaEngine.rollType(GachaEngine.weightsFor(cfg, chestNum));
        return switch (type) {
            case KEY_PET -> new GachaEngine.Roll(type, GachaEngine.rollKeyRarity(cfg, chestNum), 0, null, 0);
            case POINT_CARD -> new GachaEngine.Roll(type, null, GachaEngine.rollPointCard(cfg, chestNum), null, 0);
            case ORE -> GachaEngine.rollOre(cfg);
            default -> new GachaEngine.Roll(type, null, 0, null, 0);
        };
    }

    /** Nòng quay CS:GO: marker chạy ngang nhanh dần chậm dần rồi dừng, sau đó trả thưởng. */
    private static void spinAnimation(ServerPlayer player, GachaEngine.Roll roll, int step) {
        var sched = RankQuestAPI.scheduler();
        if (sched == null) {
            SPINNING.remove(player.getUUID());
            deliverReward(player, roll);
            return;
        }
        // Nhận container đang mở của player để vẽ nòng
        SimpleContainer strip = spinStripOf(player);
        if (strip != null) {
            int markerSlot = 18 + (step % 9);
            for (int i = 18; i <= 26; i++) {
                strip.setItem(i, GpItems.pane());
            }
            strip.setItem(markerSlot, GpItems.button(Items.GOLD_NUGGET,
                    "§e★ " + step + " §7..."));
        }
        if (step >= 24) {
            SPINNING.remove(player.getUUID());
            if (strip != null) {
                strip.setItem(22, resultIcon(roll));
            }
            player.sendSystemMessage(Component.literal(resultMessage(roll)));
            deliverReward(player, roll);
            return;
        }
        // Chậm dần: delay tăng dần 2 -> 6 ticks
        int delay = step < 12 ? 2 : (step < 20 ? 4 : 6);
        sched.laterTicks(delay, () -> spinAnimation(player, roll, step + 1));
    }

    private static SimpleContainer spinStripOf(ServerPlayer player) {
        if (player.containerMenu instanceof CoreMenu menu
                && menu.container() instanceof SimpleContainer simple
                && simple.getContainerSize() == 54) {
            return simple;
        }
        return null;
    }

    private static ItemStack resultIcon(GachaEngine.Roll roll) {
        return switch (roll.type()) {
            case KEY_PET -> GpItems.button(Items.NETHER_STAR,
                    "§e🔑 Key Pet " + roll.rarity().displayName());
            case POINT_CARD -> GpItems.button(Items.SUNFLOWER,
                    "§b💎 Thẻ Point §f" + roll.points());
            case ORE -> GpItems.button(Items.RAW_IRON, "§f⛏ Quặng x" + roll.oreCount());
            default -> GpItems.button(Items.BARRIER, "§cRỗng!");
        };
    }

    private static String resultMessage(GachaEngine.Roll roll) {
        return switch (roll.type()) {
            case KEY_PET -> "§e🔑 Trúng Key Pet " + roll.rarity().displayName() + "§e!";
            case POINT_CARD -> "§b💎 Trúng Thẻ Point §f" + roll.points() + " Point§b!";
            case ORE -> "§f⛏ Trúng " + roll.oreCount() + "x quặng!";
            default -> "§7Lần này hụt rồi... thử lại nhé!";
        };
    }

    // ================= Trả thưởng =================

    private static void deliverReward(ServerPlayer player, GachaEngine.Roll roll) {
        switch (roll.type()) {
            case KEY_PET -> giveKey(player, roll.rarity());
            case POINT_CARD -> givePointCard(player, roll.points());
            case ORE -> giveOre(player, roll.oreItem(), roll.oreCount());
            case EMPTY -> {
            }
        }
    }

    private static void giveKey(ServerPlayer player, GpPetRarity rarity) {
        ItemStack key = GpItems.petKey(rarity);
        if (!player.getInventory().add(key)) {
            player.drop(key, false);
            player.sendSystemMessage(Component.literal("§eTúi đầy - Key rơi xuống đất!"));
        }
    }

    private static void givePointCard(ServerPlayer player, long points) {
        ItemStack card = GpItems.pointCard(points);
        if (!player.getInventory().add(card)) {
            player.drop(card, false);
        }
    }

    private static void giveOre(ServerPlayer player, String oreId, int count) {
        try {
            var id = net.minecraft.resources.Identifier.parse(oreId);
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            ItemStack stack = new ItemStack(item, count);
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
            }
        } catch (Exception e) {
            player.sendSystemMessage(Component.literal("§7(Quặng lỗi id: " + oreId + ")"));
        }
    }
}
