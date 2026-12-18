package com.rankquest.gui;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;

/**
 * Menu rương chỉ-hiển-thị server-side: chặn mọi thao tác lấy/đặt/kéo/shift-click.
 * Chỉ slot có action mới xử lý click. Không phụ thuộc module nào.
 */
public class CoreMenu extends ChestMenu {

    public interface SlotAction {
        void click(net.minecraft.server.level.ServerPlayer player, int button, ClickType clickType);
    }

    private final SimpleContainer container;
    private final Map<Integer, SlotAction> actions;
    private final UUID owner;
    private boolean closed;

    public CoreMenu(int syncId, Inventory playerInventory, SimpleContainer container, int rows,
                    UUID owner, Map<Integer, SlotAction> actions) {
        super(rows >= 6 ? MenuType.GENERIC_9x6
                        : rows == 5 ? MenuType.GENERIC_9x5
                        : rows == 4 ? MenuType.GENERIC_9x4
                        : rows == 3 ? MenuType.GENERIC_9x3
                        : MenuType.GENERIC_9x2,
                syncId, playerInventory, container, rows);
        this.container = container;
        this.actions = actions;
        this.owner = owner;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (closed || !(player instanceof net.minecraft.server.level.ServerPlayer sp)) {
            return;
        }
        if (!owner.equals(sp.getUUID())) {
            return;
        }
        if (slotId < 0 || slotId >= container.getContainerSize()) {
            return;
        }
        SlotAction action = actions.get(slotId);
        if (action != null) {
            action.click(sp, button, clickType);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return false;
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
        closed = true;
        super.removed(player);
    }

    public SimpleContainer container() {
        return container;
    }
}
