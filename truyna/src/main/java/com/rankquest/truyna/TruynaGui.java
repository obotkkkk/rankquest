package com.rankquest.truyna;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.NameKey;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /truyna - GUI 27 o (GENERIC_9x3).
 *
 * O 13:
 *  - ACTIVE: dau nguoi choi muc tieu + ten/thuong/thoi gian con lai (cap nhat moi giay).
 *  - CLAIMED/EXPIRED: dong ho + thoi gian con lai den lan boc muc tieu tiep theo.
 *
 * Khong goi super.clicked -> khong lay duoc item; quickMoveStack tra ItemStack.EMPTY.
 */
public final class TruynaGui {

    private static final int CENTER = 13;
    private static final Set<TruynaMenu> OPEN = ConcurrentHashMap.newKeySet();
    /** Cache profile de khong goi Mojang moi giay. */
    private static final Map<String, ResolvableProfile> PROFILES = new ConcurrentHashMap<>();
    private static final Set<String> RESOLVING = ConcurrentHashMap.newKeySet();
    private static final Set<String> RESOLVED = ConcurrentHashMap.newKeySet();

    private TruynaGui() {
    }

    public static void open(ServerPlayer player) {
        SimpleContainer container = new SimpleContainer(27);
        for (int slot = 0; slot < 27; slot++) {
            if (slot != CENTER) {
                container.setItem(slot, pane());
            }
        }
        String title = TruynaConfig.get().messages.gui_title;
        player.openMenu(new SimpleMenuProvider((syncId, playerInventory, p) -> {
            TruynaMenu menu = new TruynaMenu(syncId, playerInventory, container, player);
            OPEN.add(menu);
            menu.refresh();
            return menu;
        }, Component.literal(title == null ? "§c§l✦ TRUY NÃ ✦" : title)));
    }

    /** Goi moi giay tu server tick de cap nhat dong ho tren GUI dang mo. */
    public static void tick() {
        if (OPEN.isEmpty()) {
            return;
        }
        for (TruynaMenu menu : OPEN) {
            ServerPlayer player = menu.owner;
            if (player == null || player.containerMenu != menu || player.hasDisconnected()) {
                OPEN.remove(menu);
                continue;
            }
            menu.refresh();
            menu.broadcastChanges();
        }
    }

    static final class TruynaMenu extends ChestMenu {

        private final SimpleContainer container;
        private final ServerPlayer owner;

        TruynaMenu(int syncId, Inventory playerInventory, SimpleContainer container, ServerPlayer owner) {
            super(MenuType.GENERIC_9x3, syncId, playerInventory, container, 3);
            this.container = container;
            this.owner = owner;
        }

        void refresh() {
            TruynaManager manager = TruyNaModule.manager();
            TruynaState state = manager.current();
            long now = System.currentTimeMillis();
            boolean active = state != null && state.status() == TruynaStatus.ACTIVE && state.isActive(now);
            container.setItem(CENTER, active ? activeItem(state, now) : waitingItem(state, manager, now));
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType, Player player) {
            // Khong goi super: nguoi choi khong lay duoc item (Esc de dong).
        }

        @Override
        public ItemStack quickMoveStack(Player player, int index) {
            return ItemStack.EMPTY;
        }

        @Override
        public void removed(Player player) {
            OPEN.remove(this);
            super.removed(player);
        }
    }

    private static ItemStack activeItem(TruynaState state, long now) {
        String display = TruyNaModule.displayName(state.target());
        TruynaConfig.Messages msg = TruynaConfig.get().messages;

        ItemStack head = new ItemStack(Items.PLAYER_HEAD);
        head.set(DataComponents.PROFILE, profile(display));
        head.set(DataComponents.CUSTOM_NAME, Component.literal(
                TruynaText.fill(msg.gui_active_name, "target", display)));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§8§m                             "));
        lore.add(Component.literal("§7Tên người chơi: §f" + display));
        lore.add(Component.literal("§7Tiền thưởng: §e" + state.reward() + " Point"));
        lore.add(Component.literal("§7Thời gian còn lại: §a" + TruynaTime.hms(state.expiresAt() - now)));
        lore.add(Component.literal("§8§m                             "));
        lore.add(Component.literal("§7Hạ gục mục tiêu này để nhận thưởng!"));
        lore.add(Component.literal("§7Nếu không ai săn được, phiên sẽ kết thúc khi hết giờ."));
        head.set(DataComponents.LORE, new ItemLore(lore));
        head.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return head;
    }

    private static ItemStack waitingItem(TruynaState state, TruynaManager manager, long now) {
        TruynaConfig.Messages msg = TruynaConfig.get().messages;
        long remaining = manager.remainingMs(now);

        ItemStack clock = new ItemStack(Items.CLOCK);
        clock.set(DataComponents.CUSTOM_NAME, Component.literal(msg.gui_waiting_name));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§8§m                             "));
        lore.add(Component.literal(msg.no_target));
        if (state != null && state.status() == TruynaStatus.CLAIMED) {
            lore.add(Component.literal("§7Mục tiêu trước: §f" + TruyNaModule.displayName(state.target())
                    + " §7- bị hạ gục bởi §f" + (state.claimedBy() == null ? "?" : state.claimedBy())));
        }
        lore.add(Component.literal("§7Mục tiêu mới sau: §a" + TruynaTime.hms(remaining)));
        lore.add(Component.literal("§8§m                             "));
        lore.add(Component.literal("§7Hãy chờ phiên truy nã tiếp theo!"));
        clock.set(DataComponents.LORE, new ItemLore(lore));
        return clock;
    }

    private static ItemStack pane() {
        ItemStack stack = new ItemStack(Items.GRAY_STAINED_GLASS_PANE);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(" "));
        return stack;
    }

    /**
     * Profile cho dau nguoi choi. Offline-mode khong co skin that -> dau mac dinh;
     * online-mode se duoc resolve 1 lan roi cache lai.
     */
    private static ResolvableProfile profile(String name) {
        String key = NameKey.of(name);
        if (key.isEmpty()) {
            return ResolvableProfile.createUnresolved("");
        }
        ResolvableProfile known = PROFILES.get(key);
        if (known == null) {
            known = ResolvableProfile.createUnresolved(name);
            PROFILES.putIfAbsent(key, known);
        }
        MinecraftServer server = RankQuestAPI.server();
        if (server != null && !RESOLVED.contains(key) && RESOLVING.add(key)) {
            try {
                ResolvableProfile.createUnresolved(name)
                        .resolveProfile(server.services().profileResolver())
                        .whenComplete((gameProfile, error) -> {
                            if (gameProfile != null) {
                                PROFILES.put(key, ResolvableProfile.createResolved(gameProfile));
                            }
                            RESOLVED.add(key);
                            RESOLVING.remove(key);
                        });
            } catch (RuntimeException e) {
                RESOLVED.add(key);
                RESOLVING.remove(key);
            }
        }
        ResolvableProfile cached = PROFILES.get(key);
        return cached == null ? known : cached;
    }

    /** Dung trong test/khac: so menu dang mo. */
    public static int openCount() {
        return OPEN.size();
    }

    /** Du phong cho phan khac can ve 1 o trang. */
    static ItemStack blank(Item item) {
        return new ItemStack(item);
    }
}
