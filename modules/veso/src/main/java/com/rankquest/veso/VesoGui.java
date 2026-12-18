package com.rankquest.veso;

import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hai GUI cua module ve so.
 *
 * <ul>
 *   <li>{@code /veso} - GUI mua ve (3x9): hien 7 muc tieu hom nay va nut mua 1 ve.</li>
 *   <li>Chuot phai ve - GUI cao ve (6x9): hang tren la 7 muc tieu (slot 10..16), hang duoi la
 *       7 o chua cao (slot 28..34), nut "Mo het &amp; Nhan thuong" o slot 49.</li>
 * </ul>
 *
 * <p>Ca hai GUI khong goi {@code super.clicked} nen khong the lay/di chuyen item ra khoi GUI;
 * {@code quickMoveStack} tra ve rong, keo tha bi bo qua.</p>
 */
public final class VesoGui {

    public static final int SCRATCH_SIZE = 54;
    public static final int TARGET_SLOT_START = 10;
    public static final int SCRATCH_SLOT_START = 28;
    public static final int CLAIM_SLOT = 49;

    private static final Set<ChestMenu> OPEN = ConcurrentHashMap.newKeySet();

    private VesoGui() {
    }

    // ---------------- mua ve ----------------

    public static void openPurchase(ServerPlayer player) {
        if (player == null) {
            return;
        }
        VesoConfig config = VesoConfig.get();
        SimpleContainer container = new SimpleContainer(27);
        for (int slot = 0; slot < 27; slot++) {
            container.setItem(slot, pane());
        }
        container.setItem(4, infoItem(config));
        player.openMenu(new SimpleMenuProvider((syncId, playerInventory, p) -> {
            BuyMenu menu = new BuyMenu(syncId, playerInventory, container, player);
            OPEN.add(menu);
            menu.render();
            menu.refreshTargets();
            return menu;
        }, Component.literal(config.messages.purchase_title)));
    }

    /** Mo thang GUI cao ve khi nguoi choi chuot phai ve hop le. */
    public static void openScratch(ServerPlayer player, String ticketId) {
        if (player == null || ticketId == null) {
            return;
        }
        VesoConfig config = VesoConfig.get();
        VesoModule.manager().loadScratchAsync(ticketId, player.getUUID().toString(), snapshot -> {
            if (snapshot.error() != null) {
                boolean foreign = snapshot.ticket() != null
                        && !snapshot.ticket().ownerUuid().equals(player.getUUID().toString());
                if (!foreign) {
                    // Ve het han / khong ton tai: huy luon vat pham trong tui.
                    VesoItemFactory.removeFromInventory(player, ticketId);
                }
                player.sendSystemMessage(Component.literal(config.messages.prefix + snapshot.error()));
                return;
            }
            if (snapshot.ticket() == null) {
                return;
            }
            SimpleContainer container = new SimpleContainer(SCRATCH_SIZE);
            player.openMenu(new SimpleMenuProvider((syncId, playerInventory, p) -> {
                ScratchMenu menu = new ScratchMenu(syncId, snapshot, container, player);
                OPEN.add(menu);
                menu.render();
                return menu;
            }, Component.literal(config.messages.scratch_title + " §8#" + shortId(ticketId))));
        });
    }

    /** Dong moi GUI ve so dang mo (dung khi tat server / purge ve het han). */
    public static void closeAll() {
        OPEN.clear();
    }

    public static int openCount() {
        return OPEN.size();
    }

    // ---------------- item ----------------

    private static ItemStack pane() {
        ItemStack stack = new ItemStack(Items.GRAY_STAINED_GLASS_PANE);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(" "));
        return stack;
    }

    private static ItemStack infoItem(VesoConfig config) {
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§d§l✉ VÉ SỐ HẰNG NGÀY"));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7Giá vé: §e" + PointAmount.format(config.price()) + " Point"));
        lore.add(Component.literal("§7Ngày: §f" + VesoTime.today(config.zone())));
        lore.add(Component.literal("§7Mua không giới hạn số vé/ngày."));
        lore.add(Component.literal("§8Mỗi vé mua được cộng vào quỹ máy chủ."));
        lore.add(Component.literal("§8Vé chỉ dùng trong ngày, hết hạn lúc 00:00."));
        lore.add(Component.literal(""));
        lore.add(Component.literal("§7Chuột phải vé trong túi để cào."));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    private static ItemStack targetItem(String itemId, int index) {
        ItemStack stack = itemIcon(itemId);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                "§d§l" + (index + 1) + ". §f" + VesoItems.displayName(itemId)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7Vật phẩm mục tiêu hôm nay"));
        lore.add(Component.literal("§8" + itemId));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    private static ItemStack hiddenSlot(int index) {
        ItemStack stack = new ItemStack(Items.GRAY_STAINED_GLASS_PANE);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.literal("§8§lÔ " + (index + 1) + " §7- chưa cào"));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal(VesoConfig.get().messages.scratch_lore));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }

    private static ItemStack revealedSlot(String itemId, int index, boolean matched) {
        ItemStack stack = itemIcon(itemId);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                (matched ? "§a§l✔ §f" : "§7✘ §f") + VesoItems.displayName(itemId)));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§8Ô " + (index + 1) + " - " + VesoConfig.get().messages.revealed_lore));
        lore.add(Component.literal(matched
                ? VesoConfig.get().messages.match
                : VesoConfig.get().messages.no_match));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        if (matched) {
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    private static ItemStack claimButton(int matches, long reward, boolean allRevealed, boolean claimed) {
        VesoConfig.Messages msg = VesoConfig.get().messages;
        ItemStack stack = new ItemStack(claimed ? Items.LIME_DYE : Items.GOLD_INGOT);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                claimed ? "§a§l✔ Đã nhận thưởng" : msg.claim_button));
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7Trùng khớp: §e" + matches + "§7/" + VesoItems.SLOTS));
        lore.add(Component.literal("§7Thưởng: §e" + PointAmount.format(java.math.BigDecimal.valueOf(reward))
                + " Point"));
        lore.add(Component.literal(""));
        if (claimed) {
            lore.add(Component.literal("§8Vé này đã được thanh toán."));
        } else if (allRevealed) {
            lore.add(Component.literal("§aClick để nhận thưởng"));
        } else {
            lore.add(Component.literal(msg.claim_lore));
        }
        stack.set(DataComponents.LORE, new ItemLore(lore));
        if (!claimed) {
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    private static ItemStack itemIcon(String itemId) {
        try {
            Identifier id = Identifier.tryParse(itemId == null ? "" : itemId);
            if (id != null) {
                var item = BuiltInRegistries.ITEM.get(id);
                if (item.isPresent()) {
                    return new ItemStack(item.get());
                }
            }
        } catch (RuntimeException ignored) {
            // id la -> dung icon mac dinh
        }
        return new ItemStack(Items.STONE);
    }

    private static String shortId(String ticketId) {
        return ticketId == null ? "?" : ticketId.substring(Math.max(0, ticketId.length() - 6));
    }

    private static void play(ServerPlayer player, net.minecraft.sounds.SoundEvent sound, float pitch) {
        if (player == null) {
            return;
        }
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(), sound,
                SoundSource.MASTER, 0.7f, pitch);
    }

    // ---------------- GUI mua ve ----------------

    private static final class BuyMenu extends ChestMenu {
        private final SimpleContainer container;
        private final ServerPlayer owner;
        private boolean closed;

        BuyMenu(int syncId, Inventory playerInventory, SimpleContainer container, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, syncId, playerInventory, container, 3);
            this.container = container;
            this.owner = owner;
        }

        void render() {
            container.setItem(4, infoItem(VesoConfig.get()));
            container.setItem(22, buyButton());
        }

        void refreshTargets() {
            VesoModule.manager().todayAsync((day, created) -> {
                applyDay(day);
                if (!closed) {
                    broadcastChanges();
                }
            });
        }

        void applyDay(VesoRepository.Day day) {
            String[] targets = day == null ? VesoModule.manager().cachedTargets() : day.targets();
            for (int i = 0; i < VesoItems.SLOTS; i++) {
                int slot = TARGET_SLOT_START + i;
                if (targets != null && i < targets.length && targets[i] != null) {
                    container.setItem(slot, targetItem(targets[i], i));
                } else {
                    container.setItem(slot, pane());
                }
            }
            container.setItem(22, buyButton());
        }

        private ItemStack buyButton() {
            VesoConfig config = VesoConfig.get();
            ItemStack stack = new ItemStack(Items.EMERALD);
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(
                    VesoItemFactory.fill(config.messages.buy_button, "price",
                            PointAmount.format(config.price()))));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal(config.messages.buy_lore));
            lore.add(Component.literal("§7Hạn mức: §akhông giới hạn"));
            lore.add(Component.literal("§8Vé vào túi ngay sau khi mua"));
            stack.set(DataComponents.LORE, new ItemLore(lore));
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            return stack;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (closed || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (slotId != 22) {
                return; // cac o khac chi de xem
            }
            VesoManager manager = VesoModule.manager();
            manager.purchaseAsync(serverPlayer, result -> {
                VesoConfig config = VesoConfig.get();
                if (!result.ok()) {
                    serverPlayer.sendSystemMessage(Component.literal(config.messages.prefix
                            + (result.error() == null ? "§cKhông mua được vé." : result.error())));
                    return;
                }
                ItemStack ticket = VesoItemFactory.create(result.ticketId(), manager.todayKey());
                VesoItemFactory.give(serverPlayer, ticket);
                serverPlayer.sendSystemMessage(Component.literal(config.messages.prefix
                        + VesoItemFactory.fill(config.messages.bought, "price",
                        PointAmount.format(config.price()))));
                play(serverPlayer, SoundEvents.PLAYER_LEVELUP, 1.4f);
            });
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public void removed(Player player) {
            closed = true;
            OPEN.remove(this);
            super.removed(player);
        }
    }

    // ---------------- GUI cao ve ----------------

    private static final class ScratchMenu extends ChestMenu {
        private final ServerPlayer owner;
        private final String ticketId;
        private final String day;
        private final String[] items;
        private final String[] targets;
        private final SimpleContainer container;
        private int mask;
        private boolean claimed;
        private boolean busy;
        private boolean closed;

        ScratchMenu(int syncId, VesoManager.ScratchSnapshot snapshot, SimpleContainer container,
                    ServerPlayer owner) {
            super(MenuType.GENERIC_9x6, syncId, owner.getInventory(), container, 6);
            this.owner = owner;
            this.container = container;
            this.ticketId = snapshot.ticket().ticketId();
            this.day = snapshot.ticket().day();
            this.items = snapshot.ticket().items();
            this.targets = snapshot.day() == null
                    ? VesoModule.manager().cachedTargets() : snapshot.day().targets();
            this.mask = snapshot.ticket().revealedMask();
            this.claimed = snapshot.ticket().claimed();
        }

        void render() {
            if (container == null) {
                return;
            }
            for (int slot = 0; slot < SCRATCH_SIZE; slot++) {
                container.setItem(slot, pane());
            }
            VesoConfig config = VesoConfig.get();
            ItemStack header = new ItemStack(Items.BOOK);
            header.set(DataComponents.CUSTOM_NAME, Component.literal(
                    VesoItemFactory.fill(config.messages.target_row, "day", day)));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal("§7Hàng trên: 7 vật phẩm mục tiêu của ngày."));
            lore.add(Component.literal("§7Hàng dưới: 7 ô cần cào."));
            lore.add(Component.literal("§7Đã cào: §e" + VesoMath.revealedCount(mask)
                    + "§7/" + VesoItems.SLOTS));
            lore.add(Component.literal("§7Trùng khớp hiện tại: §e"
                    + VesoMath.matches(revealedItems(), targets == null ? new String[0] : targets)
                    + "§7/" + VesoItems.SLOTS));
            header.set(DataComponents.LORE, new ItemLore(lore));
            container.setItem(4, header);

            for (int i = 0; i < VesoItems.SLOTS; i++) {
                int slot = TARGET_SLOT_START + i;
                String target = targets != null && i < targets.length ? targets[i] : null;
                container.setItem(slot, target == null ? pane() : targetItem(target, i));
            }
            for (int i = 0; i < VesoItems.SLOTS; i++) {
                int slot = SCRATCH_SLOT_START + i;
                if (VesoMath.isRevealed(mask, i)) {
                    String item = items != null && i < items.length ? items[i] : null;
                    container.setItem(slot, revealedSlot(item, i, matches(item)));
                } else {
                    container.setItem(slot, hiddenSlot(i));
                }
            }
            int matches = VesoMath.matches(items == null ? new String[0] : items,
                    targets == null ? new String[0] : targets);
            long reward = claimed || VesoMath.allRevealed(mask)
                    ? VesoConfig.get().rewardFor(matches) : 0L;
            container.setItem(CLAIM_SLOT, claimButton(matches, reward, VesoMath.allRevealed(mask), claimed));
        }

        private String[] revealedItems() {
            String[] out = new String[VesoItems.SLOTS];
            for (int i = 0; i < VesoItems.SLOTS; i++) {
                out[i] = VesoMath.isRevealed(mask, i) && items != null && i < items.length
                        ? items[i] : "";
            }
            return out;
        }

        private boolean matches(String item) {
            if (item == null || targets == null) {
                return false;
            }
            int limit = 0;
            for (String target : targets) {
                if (item.equals(target)) {
                    limit++;
                }
            }
            if (limit == 0) {
                return false;
            }
            int seen = 0;
            for (int i = 0; i < VesoItems.SLOTS; i++) {
                if (items != null && i < items.length && item.equals(items[i])
                        && VesoMath.isRevealed(mask, i)) {
                    seen++;
                }
            }
            return seen <= limit;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            if (closed || busy || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (!claimed && slotId >= SCRATCH_SLOT_START
                    && slotId < SCRATCH_SLOT_START + VesoItems.SLOTS) {
                reveal(slotId - SCRATCH_SLOT_START);
                return;
            }
            if (slotId == CLAIM_SLOT && !claimed) {
                claim();
            }
        }

        private void reveal(int index) {
            if (VesoMath.isRevealed(mask, index)) {
                return;
            }
            busy = true;
            VesoModule.manager().revealAsync(ticketId, owner.getUUID().toString(), index, result -> {
                busy = false;
                if (!result.ok()) {
                    owner.sendSystemMessage(Component.literal(
                            VesoConfig.get().messages.prefix + result.error()));
                    return;
                }
                mask = result.mask();
                render();
                broadcastChanges();
                boolean matched = matches(result.itemId());
                VesoConfig.Messages msg = VesoConfig.get().messages;
                owner.sendSystemMessage(Component.literal(msg.prefix
                        + VesoItemFactory.fill(msg.revealed, "item", VesoItems.displayName(result.itemId()))
                        + (matched ? " §a✔" : "")));
                play(owner, SoundEvents.UI_BUTTON_CLICK.value(), matched ? 1.6f : 1.1f);
            });
        }

        private void claim() {
            busy = true;
            VesoModule.manager().claimAsync(owner, ticketId, result -> {
                busy = false;
                VesoConfig config = VesoConfig.get();
                if (!result.ok()) {
                    owner.sendSystemMessage(Component.literal(config.messages.prefix
                            + (result.error() == null ? "§cKhông nhận được thưởng." : result.error())));
                    return;
                }
                claimed = true;
                mask = result.mask();
                VesoItemFactory.removeFromInventory(owner, ticketId);
                render();
                broadcastChanges();
                String text = result.reward() <= 0
                        ? config.messages.claim_zero
                        : VesoItemFactory.fill(config.messages.claim_win, "reward",
                        PointAmount.format(java.math.BigDecimal.valueOf(result.reward())))
                        .replace("{matches}", String.valueOf(result.matches()));
                owner.sendSystemMessage(Component.literal(config.messages.prefix + text));
                play(owner, result.reward() > 0 ? SoundEvents.PLAYER_LEVELUP : SoundEvents.VILLAGER_NO,
                        result.reward() > 0 ? 1.2f : 1.0f);
                owner.closeContainer();
            });
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public void removed(Player player) {
            closed = true;
            OPEN.remove(this);
            super.removed(player);
        }
    }
}
