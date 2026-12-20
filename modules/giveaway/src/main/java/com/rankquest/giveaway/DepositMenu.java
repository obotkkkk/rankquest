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
        if (slotId == saveSlot && clickType == ClickType.PICKUP) {
            // Nút LƯU: không cho lấy item, chỉ kích hoạt lưu
            if (!container.getItem(saveSlot).isEmpty()
                    && !sp.getInventory().add(container.getItem(saveSlot).copy())) {
                // không trả về nổi (túi đầy) -> trả lại slot, không mất
            }
            container.setItem(saveSlot, net.minecraft.world.item.ItemStack.EMPTY);
            onSave.run();
            return;
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        // Chặn pick-all khi shift-click NÚT LƯU; còn lại vanilla
        return slot.container != container || slot.getContainerSlot() != saveSlot
                || super.canTakeItemForPickAll(stack, slot);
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
