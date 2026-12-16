package com.rankquest.shop;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * GUI Shop Hub dạng Hopper 5 ô.
 *
 * <p>Mỗi lần mở tạo container, menu và bảng action riêng cho người chơi nên
 * nhiều người chơi mở đồng thời không ảnh hưởng nhau. Toàn bộ click, shift-click,
 * drag, swap và thao tác kéo item đều bị chặn ở phía server.</p>
 */
public final class ShopHubGui {
    public static final int SLOT_COUNT = ShopRegistry.HUB_SIZE;
    public static final String TITLE = "§6§l✦ CỬA HÀNG RANKQUEST ✦";

    private ShopHubGui() {
    }

    public static void open(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ShopRegistry registry = RankQuestShop.getRegistry();
        SimpleContainer container = new SimpleContainer(SLOT_COUNT);
        ShopEntry[] entries = new ShopEntry[SLOT_COUNT];

        for (int slot = 0; slot < SLOT_COUNT; slot++) {
            ShopEntry entry = registry.getShopAtSlot(slot).orElse(null);
            entries[slot] = entry;
            container.setItem(slot, entry == null ? unavailableItem(slot) : displayItem(entry));
        }

        UUID owner = player.getUUID();
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) ->
                        new HubMenu(syncId, playerInventory, container, entries, owner, registry),
                Component.literal(TITLE)));
    }

    private static ItemStack displayItem(ShopEntry entry) {
        ItemStack stack = entry.icon();
        if (stack == null || stack.isEmpty()) {
            stack = new ItemStack(entry.id().equals(ShopRegistry.VIP_SHOP_ID)
                    ? Items.NETHER_STAR : Items.CHEST);
        }
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(entry.displayName()));
        List<Component> lines = new ArrayList<>();
        String description = entry.description();
        if (description != null && !description.isBlank()) {
            for (String line : description.split("\n")) {
                lines.add(Component.literal(line));
            }
        }
        if (!lines.isEmpty()) {
            lines.add(Component.literal(""));
        }
        lines.add(Component.literal("§aClick để mở"));
        stack.set(DataComponents.LORE, new ItemLore(lines));
        return stack;
    }

    private static ItemStack unavailableItem(int slot) {
        return item(Items.GRAY_STAINED_GLASS_PANE,
                "§8§lChưa có Shop",
                "§7Vị trí " + (slot + 1) + " chưa được đăng ký.",
                "§8Hai ô đầu dành cho Set Shop Rank và Shop VIP");
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) {
                lines.add(Component.literal(line));
            }
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    private static final class HubMenu extends HopperMenu {
        private final ShopEntry[] entries;
        private final UUID owner;
        private final ShopRegistry registry;
        private boolean closed;

        HubMenu(int syncId, Inventory playerInventory, SimpleContainer container,
                ShopEntry[] entries, UUID owner, ShopRegistry registry) {
            super(syncId, playerInventory, container);
            this.entries = entries;
            this.owner = owner;
            this.registry = registry;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (closed) {
                return;
            }
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (!owner.equals(serverPlayer.getUUID())) {
                return;
            }
            if (slotId < 0 || slotId >= SLOT_COUNT) {
                return;
            }
            ShopEntry entry = entries[slotId];
            if (entry == null) {
                return;
            }
            ShopEntry current = registry.getShop(entry.id()).orElse(null);
            if (current == null || current.slot() != slotId) {
                serverPlayer.sendSystemMessage(Component.literal(
                        "§cShop này hiện không khả dụng hoặc đã bị gỡ đăng ký."));
                return;
            }
            RankQuestShop.dispatchOpen(serverPlayer, current.openHandler());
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
            return !closed && owner.equals(player.getUUID()) && super.stillValid(player);
        }

        @Override
        public void removed(Player player) {
            closed = true;
            super.removed(player);
        }
    }
}
