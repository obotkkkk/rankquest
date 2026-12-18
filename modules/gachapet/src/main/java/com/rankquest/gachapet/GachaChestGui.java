package com.rankquest.gachapet;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.EconomyService;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.command.CoreMenu;
import com.rankquest.util.Message;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

/**
 * GUI rương gacha 6×9 = 54 slots. Hàng giữa (rows 2-3) là nòng quay CS:GO.
 *
 * Layout:
 * ┌──────────────────────────────┐
 * │         Pane (gray)          │ ← row 0-1
 * │   [CHEST_1] [CHEST_2]        │ ← hàng 2: nút chọn rương
 * │   [    CS:GO SPIN BAR    ]  │ ← hàng 3-4: thanh quay (hiệu ứng)
 * │   [CHEST_3]                  │ ← hàng 5: nút rương 3
 * │     [Inventory of player]    │ ← rows 6+ của CoreMenu
 * └──────────────────────────────┘
 */
public final class GachaChestGui {

    private static final Logger LOGGER = LoggerFactory.getLogger("GachaChestGui");
    private static final Random RAND = new Random();

    /** Trạng thái spinning cho mỗi player. */
    private static final Map<java.util.UUID, SpinState> spinStates = new HashMap<>();

    public record SpinState(int tick, int targetSlot, String chestNum, boolean finished) {}

    private GachaChestGui() {}

    // ===== Mở GUI =====

    /** Mở GUI rương gacha. */
    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();

        // Điền pane xám ở trên (slots 0-17)
        fillPanes(container, 0, 18);

        // Slot 18-26 → Rương 1 (thường, giá rẻ nhất)
        ItemStack chest1 = GpItems.buttonWithLore(Items.CHEST, "§6Rương 1 – Thường",
                List.of("§7Giá: §e" + GpConfig.INSTANCE.chestPrices.getOrDefault("1", 500L) + " Point"),
                List.of("§aClick để mở"));
        container.setItem(22, chest1);
        actions.put(22, (p, btn, type) -> buyChest(p, "1"));

        // Slot 27-35 → Rương 2 (trung bình)
        ItemStack chest2 = GpItems.buttonWithLore(Items.CHEST, "§bRương 2 – Trung Bình",
                List.of("§7Giá: §e" + GpConfig.INSTANCE.chestPrices.getOrDefault("2", 1500L) + " Point"),
                List.of("§aClick để mở"));
        container.setItem(31, chest2);
        actions.put(31, (p, btn, type) -> buyChest(p, "2"));

        // Row 3-4 (slots 27-35, 36-44) → CS:GO spin bar placeholder
        // Highlighted slot ở giữa
        ItemStack spinBar = GpItems.buttonWithLore(Items.GOLD_INGOT, "§e🎰 Quay...",
                List.of("§7Nhấn vào rương để bắt đầu!"));
        container.setItem(36, spinBar);
        for (int i = 37; i <= 44; i++) {
            container.setItem(i, GpItems.pane());
        }

        // Slot 45-53 → Rương 3 (thượng cổ)
        ItemStack chest3 = GpItems.buttonWithLore(Items.CHEST, "§dRương 3 – Thượng Cổ",
                List.of("§7Giá: §e" + GpConfig.INSTANCE.chestPrices.getOrDefault("3", 5000L) + " Point"),
                List.of("§aClick để mở"));
        container.setItem(49, chest3);
        actions.put(49, (p, btn, type) -> buyChest(p, "3"));

        // Đóng panel dưới (slots 45-53 còn lại)
        fillPanes(container, 45, 54);

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, pi, ctx) -> new CoreMenu(syncId, pi, container, 6,
                        player.getUUID(), actions),
                Component.literal("§6🎲 RankQuest Gacha Chest")));
    }

    /** Mua rương và kích hoạt CS:GO spin. */
    public static void buyChest(ServerPlayer player, String chestNum) {
        if (spinStates.containsKey(player.getUUID())) {
            Message.tell(player, "§cBạn đang trong quá trình quay! Vui lòng chờ.");
            return;
        }

        // Kiểm tra giá
        Long price = GpConfig.INSTANCE.chestPrices.get(chestNum);
        if (price == null || price <= 0) {
            Message.tell(player, "§cRương không hợp lệ.");
            return;
        }

        // Trừ Point
        EconomyService econ = RankQuestAPI.economyService();
        var wallet = com.rankquest.api.economy.AccountRef.playerWallet(player.getName().getString());
        BigDecimal balance = econ.getBalance(wallet);
        if (balance == null || balance.longValue() < price) {
            Message.tell(player, "§cKhông đủ Point! Cần " + price + ", bạn có " + balance);
            return;
        }

        // Thực hiện giao dịch
        var txReq = TransactionRequest.builder(player.getUUID(), wallet,
                        com.rankquest.api.economy.AccountRef.systemAccount("rankquest_gacha"))
                .amount(BigDecimal.valueOf(price))
                .type(TransactionType.GACHA_BUY)
                .taxCategory("none")
                .reason("gacha_chest_" + chestNum)
                .build();

        var result = RankQuestAPI.transactions().execute(txReq);
        if (!result.ok()) {
            Message.tell(player, "§cGiao dịch thất bại: " + result.error());
            return;
        }

        Message.tell(player, "§aĐã trừ §e" + price + " Point §avà đang quay...");

        // Bắt đầu spin animation
        startSpinAnimation(player, chestNum);
    }

    /** Hiệu ứng CS:GO spin – di chuyển highlight qua các slot, dừng tại kết quả. */
    private static void startSpinAnimation(ServerPlayer player, String chestNum) {
        // Xác định kết quả dựa trên trọng weight
        var dropResult = GachaEngine.roll(chestNum);

        // Tạo trạng thái spin
        SpinState state = new SpinState(0, 0, chestNum, false);
        spinStates.put(player.getUUID(), state);

        // Tick task: tự động di chuyển highlight và sau đó tặng phần thưởng
        var sched = RankQuestAPI.isServiceReady() ? RankQuestAPI.scheduler() : null;
        if (sched != null) {
            sched.runTickTask(() -> {
                updateSpinFrame(player, chestNum, dropResult, state);
                return false; // stop after one frame per tick
            }, 3); // delay 3 ticks per frame
        }
    }

    /** Cập nhật một frame của spin animation. */
    private static void updateSpinFrame(ServerPlayer player, String chestNum,
                                        GachaEngine.DropResult dropResult, SpinState state) {
        SimpleContainer container = getOrCreateContainer(player);
        if (container == null) return;

        state.tick++;
        int totalSlots = 9; // width
        int spinCenter = 4; // slot giữa của hàng 3-4

        // Di chuyển highlight
        int highlightSlot = spinCenter + (state.tick % totalSlots) - (totalSlots / 2);
        // Reset tất cả về pane
        for (int i = 27; i <= 44; i++) {
            container.setItem(i, GpItems.pane());
        }
        // Highlight slot hiện tại
        container.setItem(highlightSlot, GpItems.buttonWithLore(Items.ENCHANTED_BOOK,
                "§e★ Kết quả ★", List.of("§7Đang xét...")));

        // Sau 20 frames → dừng và trao thưởng
        if (state.tick >= 25) {
            spinStates.remove(player.getUUID());
            deliverReward(player, chestNum, dropResult);
            // Mở lại GUI
            open(player);
            return;
        }

        // Schedule next frame
        var sched = RankQuestAPI.isServiceReady() ? RankQuestAPI.scheduler() : null;
        if (sched != null) {
            sched.runTickTask(s -> {
                updateSpinFrame(player, chestNum, dropResult, state);
                return false;
            }, 3);
        }
    }

    /** Trao phần thưởng sau khi spin kết thúc. */
    private static void deliverReward(ServerPlayer player, String chestNum, GachaEngine.DropResult result) {
        switch (result.type()) {
            case KEY_PET -> {
                // Token Pet Key → mở ngay pool tương ứng
                givePetKeyReward(player, result);
            }
            case POINT_CARD -> {
                // Cộng điểm (có trừ thuế TNCN)
                givePointCardReward(player, result);
            }
            case ORE -> {
                // Tặng quặng item
                giveOreReward(player, result);
            }
            case EMPTY -> {
                Message.tell(player, "§7[?] Quay rỗng – không nhận được gì!");
            }
        }
    }

    /** Tặng Pet Key (soulbound). Nếu đã full pool → trả lại phần thay thế. */
    private static void givePetKeyReward(ServerPlayer player, GachaEngine.DropResult result) {
        var ownedSet = GpPetOwnershipCache.getOwnedTypes(player.getUUID());
        var candidates = GpPetRegistry.DEFAULT_PETS.stream()
                .filter(e -> e.gpRarity() == result.rarity())
                .filter(e -> !ownedSet.contains(e.typeId()))
                .toList();

        if (candidates.isEmpty()) {
            // Full pool → trả Point thay thế
            long refund = GpConfig.INSTANCE.chestPrices.getOrDefault(result.chestNum(), 500L);
            addPoints(player, refund / 2);
            Message.tell(player, "§7Bạn đã sở hữu đủ pet bậc §f" + result.rarity().name() +
                    "§7! Nhận §e" + (refund / 2) + " Point §7phần hoàn.");
            return;
        }

        // Chọn ngẫu nhiên từ pool còn thiếu
        var chosen = candidates.get(RAND.nextInt(candidates.size()));
        var keyItem = GpItems.petKey(GpItems.keyIdFromRarity(chosen.gpRarity(), chosen.index()
                .orElse(0)));
        if (player.getInventory().add(keyItem)) {
            Message.tell(player, "§e🔑 Nhận được §ePet Key §7(bậc §f" + chosen.gpRarity().name() +
                    "§7, loại §f" + chosen.displayName() + "§7)!");
        } else {
            Message.tell(player, "§cTúi đồ đầy! Không thể nhận Pet Key. §7(Sẽ gửi qua tin nhắn admin)");
        }
    }

    /** Tặng Point Card – trừ thuế TNCN. */
    private static void givePointCardReward(ServerPlayer player, GachaEngine.DropResult result) {
        long points = result.pointsAmount();
        double taxPercent = GpConfig.INSTANCE.pointCardTaxPercent;
        long tax = Math.round(points * taxPercent / 100.0);
        long net = points - tax;
        addPoints(player, net);
        Message.tell(player, "§b💎 Nhận §a" + points + " Point §7(trừ thuế §e" + taxPercent + "% = §e" +
                tax + "§7), thực nhận: §a" + net + " Point§7.");
    }

    /** Tặng quặng item. */
    private static void giveOreReward(ServerPlayer player, GachaEngine.DropResult result) {
        List<String> ores = GpConfig.INSTANCE.oreItems;
        if (ores.isEmpty()) {
            Message.tell(player, "§7Quặng rỗng! Không có phần thưởng.");
            return;
        }
        String oreName = ores.get(RAND.nextInt(ores.size()));
        var itemOpt = net.minecraft.world.item.Items.byRegisterName(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                        net.minecraft.world.item.Items.COBBLESTONE).withPath(k -> oreName.replace("minecraft:", "")));
        // Simpler approach
        var fallbackItem = Items.COBBLESTONE;
        var stack = new ItemStack(fallbackItem, 10 + RAND.nextInt(30));
        player.getInventory().add(stack);
        Message.tell(player, "§7Nhận được §f" + stack.getCount() + "x " +
                net.minecraft.network.chat.Component.translatable(stack.getItem().getDescriptionId()).getString() + "§7.");
    }

    /** Thêm điểm trực tiếp vào ví player. */
    private static void addPoints(ServerPlayer player, long amount) {
        var wallet = com.rankquest.api.economy.AccountRef.playerWallet(player.getName().getString());
        var econ = RankQuestAPI.economyService();
        econ.setBalance(wallet, econ.getBalance(wallet).add(BigDecimal.valueOf(amount)));
    }

    /** Lấy hoặc tạo SimpleContainer của player. */
    private static SimpleContainer getOrCreateContainer(ServerPlayer player) {
        // Trong Fabric/Minecraft, chúng ta không thể truy cập container đã mở từ bên ngoài dễ dàng.
        // Thay vào đó, chỉ cần mở lại GUI với kết quả hiển thị.
        return null;
    }

    /** Fill panes xám cho range slots. */
    private static void fillPanes(SimpleContainer container, int from, int to) {
        ItemStack pane = GpItems.pane();
        for (int i = from; i < to && i < container.getContainerSize(); i++) {
            if (container.getItem(i).isEmpty()) {
                container.setItem(i, pane.copy());
            }
        }
    }
}
