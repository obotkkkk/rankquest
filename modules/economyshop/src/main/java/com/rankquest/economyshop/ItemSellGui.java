package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * GUI bán vật phẩm 54 ô: 45 ô đầu để đặt đồ, hàng cuối là thanh điều khiển.
 * Chỉ bán khi bấm nút; đóng GUI trả lại toàn bộ đồ còn trong 45 ô.
 */
public final class ItemSellGui {
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private static final int INPUT_SLOTS = 45;
    private static final int SIZE = 54;
    private static final int BACK_SLOT = 45;
    private static final int INFO_SLOT = 49;
    private static final int SELL_SLOT = 53;

    private ItemSellGui() {
    }

    public static void open(ServerPlayer player) {
        if (player == null) return;
        SimpleContainer container = new SimpleContainer(SIZE);
        ItemStack pane = ShopGuiUtil.button(Items.GRAY_STAINED_GLASS_PANE, " ");
        for (int s = INPUT_SLOTS; s < SIZE; s++) {
            if (s != INFO_SLOT && s != SELL_SLOT && s != BACK_SLOT) {
                container.setItem(s, pane.copy());
            }
        }
        container.setItem(BACK_SLOT, backButton());
        container.setItem(INFO_SLOT, totalItem(BigDecimal.ZERO, 0));
        container.setItem(SELL_SLOT, sellButton(BigDecimal.ZERO));
        UUID owner = player.getUUID();
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new SellMenu(syncId, playerInventory, container, owner),
                Component.literal("§2§lBÁN VẬT PHẨM")));
    }

    private static ItemStack totalItem(BigDecimal total, int count) {
        return ShopGuiUtil.button(Items.PAPER,
                "§6§lTổng tạm tính: §e" + PointAmount.format(total) + " Point",
                "§7Vật phẩm bán được: §f" + count,
                "§7Bấm nút Bán để nhận Point");
    }

    private static ItemStack sellButton(BigDecimal total) {
        return ShopGuiUtil.button(Items.LIME_CONCRETE, "§a§lBÁN",
                "§7Nhận §e" + PointAmount.format(total) + " Point",
                "§7Chỉ bán khi bấm nút này");
    }

    private static ItemStack backButton() {
        return ShopGuiUtil.button(Items.ARROW, "§e§l← Quay lại menu §f/shop",
                "§7Mở lại Shop Hub",
                "§7Vật phẩm đang đặt trong ô bán được trả lại túi");
    }

    /** Thoát GUI bán và mở lại Shop Hub; {@code removed()} đã trả hết đồ về túi. */
    private static void backToShop(ServerPlayer player) {
        if (player == null) {
            return;
        }
        player.closeContainer();
        try {
            com.rankquest.shop.ShopHubGui.open(player);
        } catch (Throwable t) {
            LOGGER.warn("[RankQuest] Không mở lại được Shop Hub từ /sellgui: {}", t.toString());
        }
    }

    record SellPreview(BigDecimal total, int count) {
    }

    /** Tính tổng tạm tính cho /sellgui từ đúng EconomyShopConfig (economyshop/shop.json). */
    static SellPreview preview(EconomyShopConfig config, List<ItemStack> stacks) {
        ShulkerSellEngine engine = new ShulkerSellEngine(config);
        BigDecimal total = BigDecimal.ZERO;
        int count = 0;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) continue;
            if (SellSupport.isShulker(stack)) {
                ShulkerSellEngine.Plan plan = engine.plan(stack);
                if (plan.hasSale()) {
                    total = total.add(plan.total());
                    count += plan.soldCount();
                }
            } else {
                BigDecimal price = config.sellPriceForClean(stack);
                if (price != null && price.signum() > 0) {
                    total = total.add(price.multiply(BigDecimal.valueOf(stack.getCount())));
                    count += stack.getCount();
                }
            }
        }
        return new SellPreview(total.stripTrailingZeros(), count);
    }

    private static void refreshTotal(SellMenu menu) {
        if (menu.isClosed()) return;
        EconomyShopConfig config = EconomyShop.config();
        List<ItemStack> stacks = new ArrayList<>(INPUT_SLOTS);
        for (int i = 0; i < INPUT_SLOTS; i++) {
            stacks.add(menu.container.getItem(i));
        }
        SellPreview preview = preview(config, stacks);
        menu.container.setItem(INFO_SLOT, totalItem(preview.total(), preview.count()));
        menu.container.setItem(SELL_SLOT, sellButton(preview.total()));
        menu.broadcastChanges();
    }

    private static final class SellMenu extends ChestMenu {
        private final SimpleContainer container;
        private final UUID owner;
        private boolean closed;

        SellMenu(int syncId, Inventory playerInventory, SimpleContainer container, UUID owner) {
            super(MenuType.GENERIC_9x6, syncId, playerInventory, container, 6);
            this.container = container;
            this.owner = owner;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (closed || !(player instanceof ServerPlayer sp) || !owner.equals(sp.getUUID())) {
                return;
            }
            if (slotId < 0) {
                return; // chặn thả item ra ngoài GUI
            }
            if (slotId >= INPUT_SLOTS && slotId < SIZE) {
                if (slotId == SELL_SLOT && clickType == ClickType.PICKUP) {
                    sell(sp);
                } else if (slotId == BACK_SLOT && clickType == ClickType.PICKUP) {
                    backToShop(sp);
                }
                return; // chặn lấy item trang trí / nút điều khiển
            }
            if (clickType == ClickType.SWAP || clickType == ClickType.THROW
                    || clickType == ClickType.CLONE || clickType == ClickType.QUICK_CRAFT) {
                return; // chặn phím số, đổi offhand, ném bỏ, kéo
            }
            super.clicked(slotId, button, clickType, player);
            refreshTotal(this);
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            if (index < 0 || index >= this.slots.size()) return ItemStack.EMPTY;
            Slot slot = this.slots.get(index);
            if (slot == null || !slot.hasItem()) return ItemStack.EMPTY;
            ItemStack stack = slot.getItem();
            ItemStack copy = stack.copy();
            if (index < INPUT_SLOTS) {
                // Từ ô bán -> túi người chơi
                if (!moveItemStackTo(stack, SIZE, this.slots.size(), true)) {
                    return ItemStack.EMPTY;
                }
            } else if (index >= SIZE) {
                // Từ túi người chơi -> chỉ vào 45 ô bán, không vào hàng điều khiển
                if (!moveItemStackTo(stack, 0, INPUT_SLOTS, false)) {
                    return ItemStack.EMPTY;
                }
            } else {
                return ItemStack.EMPTY; // hàng điều khiển
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if (stack.getCount() == copy.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(player, stack);
            return copy;
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
            return slot.index < INPUT_SLOTS;
        }

        @Override
        public boolean canDragTo(Slot slot) {
            return false;
        }

        @Override
        public boolean stillValid(Player player) {
            return !closed && owner.equals(player.getUUID());
        }

        @Override
        public void removed(Player player) {
            if (closed) {
                return;
            }
            closed = true;
            try {
                if (player instanceof ServerPlayer sp) {
                    ItemStack carried = getCarried();
                    if (!carried.isEmpty()) {
                        setCarried(ItemStack.EMPTY);
                        SellSupport.returnOrDrop(sp, carried);
                    }
                    for (int i = 0; i < INPUT_SLOTS; i++) {
                        ItemStack stack = container.getItem(i);
                        if (!stack.isEmpty()) {
                            container.setItem(i, ItemStack.EMPTY);
                            SellSupport.returnOrDrop(sp, stack);
                        }
                    }
                    sp.getInventory().setChanged();
                }
                container.setChanged();
            } finally {
                super.removed(player);
            }
        }

        private void sell(ServerPlayer player) {
            String name = player.getName().getString();
            if (!ShopLocks.tryLock(player)) {
                player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
                return;
            }
            boolean handedOff = false;
            try {
                EconomyShopConfig config = EconomyShop.config();
                ShulkerSellEngine shulkerEngine = new ShulkerSellEngine(config);
                ShulkerSellEngine.Plan[] plans = new ShulkerSellEngine.Plan[INPUT_SLOTS];
                boolean[] sellable = new boolean[INPUT_SLOTS];
                BigDecimal total = BigDecimal.ZERO;
                int sold = 0;

                // 1) Lập kế hoạch, chưa sửa gì.
                for (int i = 0; i < INPUT_SLOTS; i++) {
                    ItemStack stack = container.getItem(i);
                    if (stack.isEmpty()) continue;
                    if (SellSupport.isShulker(stack)) {
                        ShulkerSellEngine.Plan plan = shulkerEngine.plan(stack);
                        plans[i] = plan;
                        if (plan.hasSale()) {
                            sellable[i] = true;
                            total = total.add(plan.total());
                            sold += plan.soldCount();
                        }
                    } else {
                        BigDecimal price = config.sellPriceForClean(stack);
                        if (price != null && price.signum() > 0) {
                            sellable[i] = true;
                            total = total.add(price.multiply(BigDecimal.valueOf(stack.getCount())));
                            sold += stack.getCount();
                        }
                    }
                }
                if (sold == 0) {
                    player.sendSystemMessage(Component.literal(
                            "§cKhông có vật phẩm có giá trong giao diện."));
                    return;
                }
                if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
                    player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
                    return;
                }

                // 2) Rút toàn bộ đồ ra bộ đệm để không bị đổi chỗ trong lúc giao dịch.
                List<ItemStack> failureBuffer = new ArrayList<>();
                List<ItemStack> successReturn = new ArrayList<>();
                for (int i = 0; i < INPUT_SLOTS; i++) {
                    ItemStack stack = container.getItem(i);
                    if (stack.isEmpty()) continue;
                    container.setItem(i, ItemStack.EMPTY);
                    failureBuffer.add(stack.copy());
                    if (sellable[i]) {
                        if (plans[i] != null && plans[i].hasSale()) {
                            ItemStack updated = plans[i].updatedShulker();
                            if (updated != null && !updated.isEmpty()) {
                                successReturn.add(updated);
                            }
                        }
                        // item thường đã bán: không trả lại
                    } else {
                        // vật phẩm không bán được: trả lại sau khi giao dịch xong
                        successReturn.add(stack.copy());
                    }
                }
                container.setChanged();
                refreshTotal(this);

                String idem = "shop.sell.eco:" + NameKey.of(name) + ":gui:"
                        + sold + ":" + UUID.randomUUID();
                handedOff = true;
                final int finalSold = sold;
                final BigDecimal finalTotal = total;
                ShopPayments.sellAsync(player, "gui x" + finalSold, finalSold, finalTotal, idem,
                        result -> {
                        try {
                            if (!result.ok()) {
                                SellSupport.returnBuffer(player, failureBuffer);
                                player.sendSystemMessage(Component.literal("§c" + (result.error() == null
                                        ? "Giao dịch thất bại, vật phẩm đã được trả lại."
                                        : result.error())));
                                return;
                            }
                            SellSupport.returnBuffer(player, successReturn);
                            RankQuestAPI.database().audit(name, SellCommands.REASON_SELL,
                                    "gui x" + finalSold,
                                    "total=" + finalTotal.toPlainString()
                                            + " tax=" + result.taxAmount().toPlainString()
                                            + " idem=" + idem, "OK");
                            String message = "§aĐã bán §e" + finalSold + "§a vật phẩm được §e"
                                    + PointAmount.format(result.receivedBySeller()) + " Point";
                            if (result.taxAmount().signum() > 0) {
                                message = message + " §7(đã trừ thuế §c"
                                        + PointAmount.format(result.taxAmount()) + " Point§7";
                                if (result.taxReduced()) {
                                    message = message + "§7, Pet giảm §a"
                                            + PointAmount.format(result.taxReduction()) + " Point§7";
                                }
                                message = message + ")";
                            }
                            player.sendSystemMessage(Component.literal(message));
                        } finally {
                            ShopLocks.unlock(name);
                            refreshTotal(this);
                        }
                });
            } finally {
                if (!handedOff) {
                    ShopLocks.unlock(name);
                }
            }
        }

        boolean isClosed() {
            return closed;
        }
    }
}
