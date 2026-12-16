package com.rankquest.shop;

import com.rankquest.economy.EconomyManager;
import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class SellGui {
    private static final int SELL_SLOTS = 26;

    private SellGui() {}

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(27);
        container.setItem(26, new ItemStack(Items.EMERALD));
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, playerInventory, p) -> new SellMenu(syncId, playerInventory, container, player),
                Component.literal("§2§lBán vật phẩm")));
    }

    private static final class SlotSale {
        final boolean shulker;
        final boolean sellable;
        final ShulkerSellEngine.Plan shulkerPlan;

        SlotSale(boolean shulker, boolean sellable, ShulkerSellEngine.Plan shulkerPlan) {
            this.shulker = shulker;
            this.sellable = sellable;
            this.shulkerPlan = shulkerPlan;
        }
    }

    private static final class SellMenu extends ChestMenu {
        private final SimpleContainer container;
        private final ServerPlayer owner;

        SellMenu(int syncId, Inventory playerInventory, SimpleContainer container, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, syncId, playerInventory, container, 3);
            this.container = container;
            this.owner = owner;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, net.minecraft.world.entity.player.Player player) {
            if (slotId == 26 && player instanceof ServerPlayer sp && sp.getUUID().equals(owner.getUUID())) {
                sell(sp);
                return;
            }
            super.clicked(slotId, button, clickType, player);
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            if (index >= 27) return super.quickMoveStack(player, index);
            return ItemStack.EMPTY;
        }

        private void sell(ServerPlayer player) {
            if (!SellCommands.beginSale(player)) {
                player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
                return;
            }
            try {
                ShulkerSellEngine shulkerEngine = new ShulkerSellEngine(ShopModule.sellConfig());
                List<SlotSale> plans = new ArrayList<>(SELL_SLOTS);
                BigDecimal total = BigDecimal.ZERO;
                int sold = 0;

                // 1) Lập kế hoạch và xác thực toàn bộ dữ liệu, chưa sửa bất kỳ ItemStack nào.
                for (int slot = 0; slot < SELL_SLOTS; slot++) {
                    ItemStack stack = container.getItem(slot);
                    if (stack.isEmpty()) {
                        plans.add(new SlotSale(false, false, null));
                        continue;
                    }
                    if (SellCommands.isShulker(stack)) {
                        ShulkerSellEngine.Plan plan = shulkerEngine.plan(stack);
                        plans.add(new SlotSale(true, plan.hasSale(), plan));
                        if (plan.hasSale()) {
                            total = total.add(plan.total());
                            sold += plan.soldCount();
                        }
                    } else {
                        BigDecimal price = ShopModule.sellConfig().priceFor(SellCommands.registryId(stack));
                        boolean sellable = price != null && price.signum() > 0;
                        plans.add(new SlotSale(false, sellable, null));
                        if (sellable) {
                            total = total.add(price.multiply(BigDecimal.valueOf(stack.getCount())));
                            sold += stack.getCount();
                        }
                    }
                }

                if (sold == 0) {
                    player.sendSystemMessage(Component.literal("§cKhông có vật phẩm có giá trong giao diện."));
                    return;
                }

                // 2) Ghi nhận Point durable trước; nếu thất bại thì inventory/GUI giữ nguyên.
                EconomyManager.DecimalResult result = SellCommands.creditWithReason(player, total,
                        "shop.sell.gui",
                        "shop.sell.gui:" + player.getUUID() + ":" + System.nanoTime());
                if (!result.ok()) {
                    player.sendSystemMessage(Component.literal(
                            "§cGiao dịch thất bại, vật phẩm chưa bị thay đổi."));
                    return;
                }

                // 3) Chỉ sau khi Point commit thành công mới cập nhật/xóa item và trả lại đồ giữ được.
                for (int slot = 0; slot < SELL_SLOTS; slot++) {
                    ItemStack stack = container.getItem(slot);
                    if (stack.isEmpty()) continue;
                    SlotSale planned = plans.get(slot);
                    if (planned.shulker) {
                        if (planned.sellable) {
                            ItemStack updated = planned.shulkerPlan.updatedShulker();
                            if (updated != null && !updated.isEmpty()) {
                                SellCommands.returnOrDrop(player, updated);
                            }
                        } else {
                            SellCommands.returnOrDrop(player, stack);
                        }
                        container.setItem(slot, ItemStack.EMPTY);
                    } else if (planned.sellable) {
                        container.setItem(slot, ItemStack.EMPTY);
                    } else {
                        SellCommands.returnOrDrop(player, stack);
                        container.setItem(slot, ItemStack.EMPTY);
                    }
                }
                container.setChanged();
                player.sendSystemMessage(Component.literal("§aĐã bán §e" + sold
                        + "§a vật phẩm được §e" + PointAmount.format(total) + " Point"));
            } finally {
                SellCommands.endSale(player);
            }
        }
    }
}
