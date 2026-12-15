package com.rankquest.rank;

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

/**
 * GUI /rank: 6 hang, vien kinh mau, 28 rank/trang, nut lui/sang trang, kho rank, ve, dong.
 * Moi rank 1 item; click = mua (co man xac nhan) hoac dung rank.
 */
public final class RankGui {

    private static final int PER_PAGE = 28;
    private static final int[] CONTENT_SLOTS = contentSlots();

    private RankGui() {
    }

    private static int[] contentSlots() {
        List<Integer> slots = new ArrayList<>();
        for (int row = 1; row <= 4; row++) {
            for (int col = 1; col <= 7; col++) {
                slots.add(row * 9 + col);
            }
        }
        return slots.stream().mapToInt(Integer::intValue).toArray();
    }

    private static RankManager manager() {
        return RankQuestRank.manager();
    }

    // ---------------- GUI chinh ----------------

    public static void open(ServerPlayer player, int page) {
        String playerName = player.getName().getString();
        manager().rankSnapshotAsync(playerName, snapshot -> openWithSnapshot(player, page, snapshot));
    }

    private static void openWithSnapshot(ServerPlayer player, int page, RankManager.RankSnapshot snapshot) {
        List<RankDef> ranks = manager().store().all();
        int pages = Math.max(1, (ranks.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);

        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);

        String playerName = player.getName().getString();
        String activeId = snapshot.activeId();
        int balance = snapshot.balance();

        int from = (p - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE; i++) {
            int index = from + i;
            if (index >= ranks.size()) {
                break;
            }
            RankDef rank = ranks.get(index);
            int slot = CONTENT_SLOTS[i];
            boolean owned = snapshot.owned().contains(rank.id());
            boolean active = rank.id().equals(activeId);
            inv.setItem(slot, rankItem(rank, owned, active, balance));
            actions.put(slot, sp -> {
                if (active) {
                    say(sp, "§7Rank này đang được dùng.");
                } else if (owned) {
                    manager().setActive(sp.getName().getString(), rank.id(),
                            msg -> { say(sp, msg); reopen(sp, p); });
                } else {
                    openConfirm(sp, rank, p);
                }
            });
        }

        // hang duoi: dieu huong
        inv.setItem(45, item(Items.ARROW, "§e« Trang trước", "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, item(Items.ARROW, "§eTrang sau »", "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(49, item(Items.BOOK, "§6Trang §e" + p + "§7/§e" + pages,
                "§7Tổng §f" + ranks.size() + " §7rank",
                "§7Rank đang dùng: §f" + (activeId == null ? "chưa có" : activeId)));
        inv.setItem(46, item(Items.CHEST, "§bKho rank", "§7Xem rank đã sở hữu"));
        inv.setItem(48, item(Items.PAPER, "§eVé của bạn: §f" + manager().tickets(playerName),
                "§7Tạo rank riêng: §e/rank create <tên>§7 (1 vé)"));
        inv.setItem(50, item(Items.ENCHANTED_BOOK, "§d§l✦ SHOP VIP",
                "§7Mua vé tạo rank riêng của bạn",
                "§8Chỉ số cao hơn rank thường",
                "§aDùng lệnh §f/shop"));
        inv.setItem(51, item(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));

        actions.put(45, sp -> open(sp, Math.max(1, p - 1)));
        actions.put(53, sp -> open(sp, Math.min(pages, p + 1)));
        actions.put(46, RankGui::openStorage);
        actions.put(50, sp -> sp.sendSystemMessage(
                net.minecraft.network.chat.Component.literal("§eMở cửa hàng bằng lệnh §f/shop §7hoặc §f/shopvip")));
        actions.put(51, ServerPlayer::closeContainer);

        openMenu(player, inv, actions, "§6§l✦ RANK SHOP ✦ §8- §7chọn rank của bạn");
    }

    // ---------------- xac nhan mua ----------------

    private static void openConfirm(ServerPlayer player, RankDef rank, int backPage) {
        SimpleContainer inv = new SimpleContainer(27);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        String playerName = player.getName().getString();
        int balance = com.rankquest.api.RankQuestAPI.economy().balanceSync(playerName);

        inv.setItem(13, item(Items.NAME_TAG, rank.prefix(),
                "§7Giá: §e" + rank.price() + " Point",
                "§7Số dư: §e" + balance + " Point",
                "§8" + rank.description()));
        boolean owned = manager().owns(playerName, rank.id());
        inv.setItem(11, item(Items.LIME_CONCRETE, "§a✔ Xác nhận mua",
                "§7Trừ §e" + rank.price() + " Point",
                "§7Số dư: §e" + balance + " Point",
                owned ? "§cBạn đã sở hữu rank này"
                        : (balance >= rank.price()
                                ? "§aClick để mua ngay"
                                : "§cKhông đủ Point (thiếu §e" + (rank.price() - balance) + "§c)")));
        inv.setItem(15, item(Items.RED_CONCRETE, "§c✘ Huỷ", "§7Quay lại danh sách"));

        actions.put(11, sp -> manager().purchase(sp.getName().getString(), rank.id(), msg -> {
            boolean ok = msg.startsWith("§a");
            // 1) chat, 2) actionbar (hien tren GUI), 3) title
            say(sp, msg);
            sp.displayClientMessage(Component.literal(msg), true);
            sp.sendSystemMessage(Component.literal(ok ? "§aMua rank thành công!" : "§cMua rank thất bại."));
            if (ok) {
                open(sp, backPage);
            } else {
                openConfirm(sp, rank, backPage); // that bai -> o lai man xac nhan de thu lai/huy
            }
        }));
        actions.put(15, sp -> open(sp, backPage));

        openMenu(player, inv, actions, "§e§lXác nhận mua rank");
    }

    // ---------------- kho rank ----------------

    public static void openStorage(ServerPlayer player) {
        openStorage(player, 1);
    }

    /** Kho rank: GUI giong /rank, 28 rank/trang, click de dung. */
    public static void openStorage(ServerPlayer player, int page) {
        String owner = player.getName().getString();
        List<RankManager.OwnedRank> owned = manager().owned(owner);
        String activeId = manager().activeRankId(owner);
        int pages = Math.max(1, (owned.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);

        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);

        int from = (p - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < owned.size(); i++) {
            RankManager.OwnedRank r = owned.get(from + i);
            int slot = CONTENT_SLOTS[i];
            boolean active = r.rankId().equals(activeId);
            List<String> lore = new ArrayList<>();
            lore.add(active ? "§a✔ Đang dùng" : "§7Click để dùng rank này");
            lore.add("§7Nguồn: §f" + sourceLabel(r.source()));
            lore.add("§7ID: §8" + r.rankId());
            com.rankquest.api.Perks perks = perksOf(owner, r.rankId());
            lore.add("");
            lore.add("§7Perk: §e+" + perks.questSlots() + " slot§7, §e+"
                    + perks.cancelPerDay() + " huỷ§7, §e+" + perks.rewardBonusPct() + "%");
            inv.setItem(slot, item(active ? Items.NETHER_STAR : Items.NAME_TAG,
                    r.prefix(), lore.toArray(new String[0])));
            actions.put(slot, sp -> {
                if (active) {
                    say(sp, "§7Rank này đang được dùng.");
                } else {
                    manager().setActive(sp.getName().getString(), r.rankId(),
                            msg -> { say(sp, msg); openStorage(sp, p); });
                }
            });
        }

        if (owned.isEmpty()) {
            inv.setItem(22, item(Items.BARRIER, "§7Kho rank trống",
                    "§7Mua rank ở §e/rank§7 hoặc tạo rank riêng ở §e/shopvip"));
        }

        inv.setItem(45, item(Items.ARROW, "§e« Trang trước", "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, item(Items.ARROW, "§eTrang sau »", "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(49, item(Items.BOOK, "§6Kho rank §8- §f" + owner,
                "§7Trang §e" + p + "§7/§e" + pages + " §8(" + owned.size() + " rank)",
                "§7Đang dùng: §f" + (activeId == null ? "chưa có" : activeId)));
        inv.setItem(48, item(Items.EMERALD, "§aShop rank", "§7Mua thêm rank ở §e/rank"));
        inv.setItem(50, item(Items.ENCHANTED_BOOK, "§d§l✦ SHOP VIP", "§7Mua vé tạo rank riêng"));
        inv.setItem(51, item(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));

        actions.put(45, sp -> openStorage(sp, Math.max(1, p - 1)));
        actions.put(53, sp -> openStorage(sp, Math.min(pages, p + 1)));
        actions.put(48, sp -> open(sp, 1));
        actions.put(50, sp -> sp.sendSystemMessage(
                net.minecraft.network.chat.Component.literal("§eMở cửa hàng bằng lệnh §f/shop §7hoặc §f/shopvip")));
        actions.put(51, ServerPlayer::closeContainer);

        openMenu(player, inv, actions, "§6§l✧ KHO RANK ✧ §8- §7" + owned.size() + " rank");
    }

    /** Perk cua 1 rank id (rank thuong hoac rank tu tao). */
    private static com.rankquest.api.Perks perksOf(String owner, String rankId) {
        RankDef def = manager().store().byId(rankId);
        if (def != null && def.perks() != null) {
            return def.perks();
        }
        CustomRanks.CustomRank custom = manager().customRanks().get(rankId);
        return custom == null || custom.perks() == null ? com.rankquest.api.Perks.NONE : custom.perks();
    }

    /** Admin xem kho rank cua nguoi khac (chi xem, khong doi duoc). */
    public static void openStorageOf(net.minecraft.server.level.ServerPlayer viewer, String target) {
        String owner = com.rankquest.util.NameKey.of(target);
        List<RankManager.OwnedRank> owned = manager().owned(owner);
        String activeId = manager().activeRankId(owner);
        com.rankquest.api.Perks perks = manager().perksFor(owner);
        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);

        int i = 0;
        for (RankManager.OwnedRank r : owned) {
            if (i >= CONTENT_SLOTS.length) {
                break;
            }
            int slot = CONTENT_SLOTS[i++];
            boolean active = r.rankId().equals(activeId);
            inv.setItem(slot, item(active ? Items.NETHER_STAR : Items.NAME_TAG,
                    r.prefix(),
                    active ? "§a✔ Đang dùng" : "§7Chưa dùng",
                    "§7Nguồn: §f" + sourceLabel(r.source()),
                    "§7ID: §8" + r.rankId()));
        }
        if (owned.isEmpty()) {
            inv.setItem(22, item(Items.BARRIER, "§7Người này chưa có rank nào",
                    "§8" + owner));
        }
        inv.setItem(49, item(Items.BOOK, "§6Kho rank của §f" + owner,
                "§7Số rank: §e" + owned.size(),
                "§7Perk: §e+" + perks.questSlots() + " slot§7, §e+" + perks.cancelPerDay()
                        + " huỷ§7, §e+" + perks.rewardBonusPct() + "%"));
        inv.setItem(51, item(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));
        actions.put(51, ServerPlayer::closeContainer);

        openMenu(viewer, inv, actions, "§6§lKHO RANK §8- §f" + owner);
    }

    // ---------------- item ----------------

    private static ItemStack rankItem(RankDef rank, boolean owned, boolean active, int balance) {
        Item icon = active ? Items.NETHER_STAR : (owned ? Items.NAME_TAG : Items.PAPER);
        List<String> lore = new ArrayList<>();
        lore.add("§7Giá: §e" + rank.price() + " Point");
        lore.add("§7Nhóm: §f" + tierLabel(rank.tier()) + " §8(bậc " + rank.roman() + ")");
        lore.add("");
        lore.add("§7Quyền lợi:");
        lore.add("§8• §7Nhiệm vụ cùng lúc: §e+" + rank.perks().questSlots());
        lore.add("§8• §7Lượt huỷ/ngày: §e+" + rank.perks().cancelPerDay());
        lore.add("§8• §7Thưởng Point: §e+" + rank.perks().rewardBonusPct() + "%");
        lore.add("");
        if (active) {
            lore.add("§a✔ Đang dùng");
        } else if (owned) {
            lore.add("§b✔ Đã sở hữu §8- click để dùng");
        } else if (balance >= rank.price()) {
            lore.add("§aClick để mua");
        } else {
            lore.add("§cThiếu §e" + (rank.price() - balance) + " Point");
        }
        return item(icon, rank.prefix(), lore.toArray(new String[0]));
    }

    private static void fillBorder(SimpleContainer inv) {
        ItemStack dark = item(Items.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack light = item(Items.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            boolean border = slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8;
            if (border) {
                inv.setItem(slot, slot % 2 == 0 ? dark : light);
            }
        }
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

    private static String tierLabel(int tier) {
        return switch (tier) {
            case 0 -> "Tân Binh";
            case 1 -> "Đồng";
            case 2 -> "Bạc";
            case 3 -> "Vàng";
            case 4 -> "Bạch Kim";
            case 5 -> "Kim Cương";
            case 6 -> "Tinh Anh";
            case 7 -> "Cao Thủ";
            case 8 -> "Đại Cao Thủ";
            case 9 -> "Tông Sư";
            case 10 -> "Bá Vương";
            case 11 -> "Truyền Thuyết";
            case 12 -> "Huyền Thoại";
            case 13 -> "Thần Thoại";
            case 14 -> "Bán Thần";
            default -> "Thần Linh";
        };
    }

    private static String sourceLabel(String source) {
        return switch (source) {
            case "PURCHASE" -> "mua bằng Point";
            case "CUSTOM" -> "tạo bằng vé";
            case "ADMIN" -> "admin cấp";
            default -> source;
        };
    }

    // ---------------- menu ----------------

    private static void openMenu(ServerPlayer player, SimpleContainer inv,
                                 Map<Integer, Consumer<ServerPlayer>> actions, String title) {
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new RankMenu(syncId, playerInventory, inv, actions),
                Component.literal(title)));
    }

    private static void reopen(ServerPlayer player, int page) {
        var server = com.rankquest.api.RankQuestAPI.server();
        if (server != null) {
            server.execute(() -> open(player, page));
        } else {
            open(player, page);
        }
    }

    private static void say(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
    }

    private static final class RankMenu extends ChestMenu {

        private final Map<Integer, Consumer<ServerPlayer>> actions;

        RankMenu(int syncId, net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.world.Container container, Map<Integer, Consumer<ServerPlayer>> actions) {
            super(typeFor(container.getContainerSize()), syncId, playerInventory, container,
                    container.getContainerSize() / 9);
            this.actions = actions;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType,
                            net.minecraft.world.entity.player.Player player) {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            Consumer<ServerPlayer> action = actions.get(slotId);
            if (action == null) {
                return; // chan lay item
            }
            action.accept(serverPlayer);
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }
    }

    /** Menu dung so hang theo kich thuoc container (9x1..9x6) - tranh loi "Container size X smaller than expected". */
    static MenuType<?> typeFor(int size) {
        return switch (Math.max(1, Math.min(6, size / 9))) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        };
    }
}
