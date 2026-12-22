package com.rankquest.giveaway;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/**
 * Menu deposit CHO PHÉP đặt/lấy đồ (khác {@code CoreMenu} chặn hết) — dùng cho admin
 * bỏ đồ thưởng vào giveaway. Hành vi:
 * <ul>
 *   <li>Slot trong rương: đặt/lấy/swap/shift-click bình thường (vanilla).</li>
 *   <li>Slot LƯU (cấu hình, mặc định 53): click = gọi onSave (lưu vào bản nháp + mở lại
 *       GUI chính). Vẫn chặn lấy item nút LƯU.</li>
 *   <li>Chỉ admin tạo giveaway được tương tác.</li>
 *   <li>Container được cache theo admin nên đóng GUI bằng ESC không mất đồ.</li>
 * </ul>
 */
public final class DepositMenu extends ChestMenu {

    private final UUID owner;
    private final SimpleContainer container;
    private final int saveSlot;
    private final Runnable onSave;
    private boolean closed;

    public DepositMenu(int syncId, Inventory playerInventory, SimpleContainer container,
                       UUID owner, int saveSlot, Runnable onSave) {
        super(MenuType.GENERIC_9x6, syncId, playerInventory, container, 6);
        this.container = container;
        this.owner = owner;
        this.saveSlot = saveSlot;
        this.onSave = onSave;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (closed || !(player instanceof net.minecraft.server.level.ServerPlayer sp)) {
            return;
        }
        if (!owner.equals(sp.getUUID())) {
            return;
        }
        // FIX: bấm LƯU không được nhận nút (trước đây add copy cục lime concrete vào túi)
        if (slotId == saveSlot) {
            if (clickType == ClickType.PICKUP) {
                container.setItem(saveSlot, net.minecraft.world.item.ItemStack.EMPTY);
                onSave.run();
            }
            // mọi kiểu click khác trên nút LƯU: bỏ qua (không swap/shift-lấy)
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        // FIX: NÚT LƯU không bao giờ lấy ra được (shift-click cũng chặn)
        if (slot.container == container && slot.getContainerSlot() == saveSlot) {
            return false;
        }
        return super.canTakeItemForPickAll(stack, slot);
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
}
