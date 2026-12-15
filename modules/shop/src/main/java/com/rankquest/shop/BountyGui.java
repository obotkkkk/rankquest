package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class BountyGui {
    private static final int[] SLOTS;
    static {
        List<Integer> slots = new ArrayList<>();
        for (int row = 1; row <= 4; row++) for (int col = 1; col <= 7; col++) slots.add(row * 9 + col);
        SLOTS = slots.stream().mapToInt(Integer::intValue).toArray();
    }
    private BountyGui() {}

    public static void open(ServerPlayer player) { open(player, 1); }

    public static void open(ServerPlayer player, int page) {
        BountyRepository repo = ShopModule.bountyRepository();
        if (repo == null || !repo.schemaReady()) {
            player.sendSystemMessage(Component.literal("§cKill Bounty chưa sẵn sàng."));
            return;
        }
        RankQuestAPI.database().async("bounty.gui-list", () -> {
            try {
                List<BountyRepository.Bounty> bounties = repo.listOpen();
                RankQuestAPI.server().execute(() -> render(player, page, bounties));
            } catch (Exception e) {
                RankQuestAPI.server().execute(() ->
                        player.sendSystemMessage(Component.literal("§cKhông đọc được danh sách Kill Bounty")));
            }
        });
    }

    private static void render(ServerPlayer player, int page, List<BountyRepository.Bounty> bounties) {
        int perPage = SLOTS.length;
        int pages = Math.max(1, (bounties.size() + perPage - 1) / perPage);
        int p = Math.min(Math.max(1, page), pages);
        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);
        int from = (p - 1) * perPage;
        for (int i = 0; i < perPage && from + i < bounties.size(); i++) {
            BountyRepository.Bounty b = bounties.get(from + i);
            int slot = SLOTS[i];
            ItemStack item = item(Items.TARGET,
                    "§c§lMỤC TIÊU §f" + b.target(),
                    "§7Thưởng: §e" + PointAmount.format(b.reward()) + " Point",
                    "§7Thuế khi trúng thưởng: §e6%",
                    "§8Mã: " + b.id(),
                    "§aClick để xem xác nhận");
            inv.setItem(slot, item);
            actions.put(slot, sp -> openConfirm(sp, b, p));
        }
        inv.setItem(45, item(Items.ARROW, "§e« Trang trước", "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, item(Items.ARROW, "§eTrang sau »", "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(49, item(Items.BOOK, "§6Trang §e" + p + "§7/§e" + pages,
                "§7Tổng §f" + bounties.size() + " bounty"));
        inv.setItem(50, item(Items.BARRIER, "§cĐóng", "§7Thoát danh sách"));
        actions.put(45, sp -> open(sp, Math.max(1, p - 1)));
        actions.put(53, sp -> open(sp, Math.min(pages, p + 1)));
        actions.put(50, ServerPlayer::closeContainer);
        openMenu(player, inv, actions, "§6§lKILL BOUNTY §8- §7" + bounties.size() + " bounty");
    }

    private static void openConfirm(ServerPlayer player, BountyRepository.Bounty b, int backPage) {
        SimpleContainer inv = new SimpleContainer(27);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        inv.setItem(13, item(Items.TARGET, "§c§l" + b.target(),
                "§7Thưởng: §e" + PointAmount.format(b.reward()) + " Point",
                "§7Người treo thưởng được giấu trong lobby"));
        inv.setItem(11, item(Items.LIME_CONCRETE, "§a✔ Nhận nhiệm vụ",
                "§7Giết đúng mục tiêu để nhận thưởng"));
        inv.setItem(15, item(Items.RED_CONCRETE, "§c✘ Huỷ / quay lại",
                "§7Người treo thưởng được hoàn tiền"));
        actions.put(11, sp -> RankQuestAPI.database().async("bounty.accept", () -> {
            BountyRepository.Operation op = ShopModule.bountyRepository()
                    .accept(b.id(), sp.getName().getString(), System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> {
                sp.sendSystemMessage(Component.literal(op.message()));
                open(sp, backPage);
            });
        }));
        actions.put(15, sp -> {
            if (b.creator().equalsIgnoreCase(sp.getName().getString())) {
                RankQuestAPI.database().async("bounty.cancel", () -> {
                    BountyRepository.Operation op = ShopModule.bountyRepository()
                            .cancel(b.id(), sp.getName().getString(), System.currentTimeMillis());
                    RankQuestAPI.server().execute(() -> {
                        sp.sendSystemMessage(Component.literal(op.message()));
                        open(sp, backPage);
                    });
                });
            } else {
                open(sp, backPage);
            }
        });
        openMenu(player, inv, actions, "§e§lXÁC NHẬN KILL BOUNTY");
    }

    private static void fillBorder(SimpleContainer inv) {
        ItemStack dark = item(Items.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack light = item(Items.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8)
                inv.setItem(slot, slot % 2 == 0 ? dark : light);
        }
    }

    private static ItemStack item(Item item, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore.length > 0) {
            List<Component> lines = new ArrayList<>();
            for (String line : lore) lines.add(Component.literal(line));
            stack.set(DataComponents.LORE, new ItemLore(lines));
        }
        return stack;
    }

    private static void openMenu(ServerPlayer player, SimpleContainer inv,
                                 Map<Integer, Consumer<ServerPlayer>> actions, String title) {
        player.openMenu(new SimpleMenuProvider((sync, pi, p) ->
                new BountyMenu(sync, pi, inv, actions), Component.literal(title)));
    }

    private static final class BountyMenu extends ChestMenu {
        private final Map<Integer, Consumer<ServerPlayer>> actions;
        BountyMenu(int sync, net.minecraft.world.entity.player.Inventory pi,
                   net.minecraft.world.Container container,
                   Map<Integer, Consumer<ServerPlayer>> actions) {
            super(MenuType.GENERIC_9x3, sync, pi, container, 3);
            this.actions = actions;
        }
        @Override public void clicked(int slotId, int button, ClickType clickType,
                                      net.minecraft.world.entity.player.Player player) {
            if (player instanceof ServerPlayer sp) {
                Consumer<ServerPlayer> action = actions.get(slotId);
                if (action != null) action.accept(sp);
            }
        }
        @Override public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }
    }
}
