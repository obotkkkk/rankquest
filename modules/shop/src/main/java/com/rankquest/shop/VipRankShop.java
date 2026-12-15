package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.rank.RankShopApi;
import com.rankquest.rank.TicketDef;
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
import com.rankquest.rank.TicketItems;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Shop VIP chuyển nguyên giao diện vé/rank từ module rank sang module shop. */
public final class VipRankShop implements ShopCategory {
    private static final int PER_PAGE = 28;
    private static final int[] SLOTS = contentSlots();

    @Override
    public String id() {
        return "vip-rank";
    }

    @Override
    public String title() {
        return "Shop VIP";
    }

    @Override
    public String icon() {
        return "NETHER_STAR";
    }

    @Override
    public List<String> lore() {
        return List.of("§7Bán vé tạo rank riêng", "§7Mua rank tự tạo bằng Point");
    }

    @Override
    public String permission() {
        return null;
    }

    @Override
    public boolean available() {
        try {
            Class.forName("com.rankquest.rank.RankShopApi");
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    @Override
    public void open(ServerPlayer player) {
        open(player, 1);
    }

    @Override
    public String command() {
        return "shopvip";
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

    private static RankShopApi api() {
        return RankShopApi.create();
    }

    public static void open(ServerPlayer player, int page) {
        VipRankShop shop = new VipRankShop();
        if (!shop.available()) {
            player.sendSystemMessage(Component.literal("§cShop VIP hiện không khả dụng vì module rank đã tắt."));
            return;
        }
        SimpleContainer inv = new SimpleContainer(27);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        String name = player.getName().getString();
        int balance = RankQuestAPI.economy().balanceSync(name);

        inv.setItem(11, item(Items.BARRIER, "§8Trang bị", "§7Sẽ mở ở bản sau"));
        inv.setItem(13, item(Items.ENCHANTED_BOOK, "§d§l✉ TẠO RANK RIÊNG",
                "§7Mua vé → tạo rank mang tên bạn",
                "§7Mỗi vé cho bộ chỉ số khác nhau",
                "§8Số dư: §e" + balance + " Point",
                "§aClick để xem các loại vé"));
        inv.setItem(15, item(Items.BARRIER, "§8Vật phẩm", "§7Sẽ mở ở bản sau"));
        inv.setItem(22, item(Items.PAPER, "§eVé đang có trong kho",
                "§7Xem ở §f/khorank§7 hoặc dùng vé trong túi",
                "§7Chuột phải vào vé để tạo rank"));
        inv.setItem(18, item(Items.ARROW, "§e« Cửa hàng", "§7Về /shop"));
        inv.setItem(26, item(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));

        actions.put(13, sp -> openTickets(sp, 1));
        actions.put(18, sp -> ShopHubGui.open(sp));
        actions.put(26, ServerPlayer::closeContainer);
        openMenu(player, inv, actions, "§6§l✦ SHOP VIP ✦ §8- §7chọn mục");
    }

    public static void openTickets(ServerPlayer player, int page) {
        if (!new VipRankShop().available()) {
            player.sendSystemMessage(Component.literal("§cShop VIP hiện không khả dụng."));
            return;
        }
        RankShopApi api = api();
        List<TicketDef> tickets = api.tickets();
        int pages = Math.max(1, (tickets.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);
        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);
        String name = player.getName().getString();
        int balance = RankQuestAPI.economy().balanceSync(name);

        int from = (p - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < tickets.size(); i++) {
            TicketDef def = tickets.get(from + i);
            int slot = SLOTS[i];
            ItemStack stack = TicketItems.of(def);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal("§7Giá: §e" + def.price() + " Point"));
            lore.add(Component.literal("§7Alias: §f" + def.shortName()));
            lore.add(Component.literal(""));
            lore.add(Component.literal("§7Chỉ số khi tạo rank:"));
            lore.add(Component.literal("§8• §7Slot nhiệm vụ: §a+" + def.questSlots()));
            lore.add(Component.literal("§8• §7Lượt huỷ/ngày: §a+" + def.cancelPerDay()));
            lore.add(Component.literal("§8• §7Thưởng Point: §a+" + def.rewardBonusPct() + "%"));
            lore.add(Component.literal("§8• §7Tên tối đa: §f" + def.maxNameLen() + " ký tự"));
            lore.add(Component.literal(""));
            lore.add(Component.literal(balance >= def.price()
                    ? "§aClick để mua vé" : "§cThiếu §e" + (def.price() - balance) + " Point"));
            stack.set(DataComponents.LORE, new ItemLore(lore));
            inv.setItem(slot, stack);
            actions.put(slot, sp -> openConfirm(sp, api, def, p));
        }

        inv.setItem(45, item(Items.ARROW, "§e« Trang trước", "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, item(Items.ARROW, "§eTrang sau »", "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(49, item(Items.BOOK, "§6Trang §e" + p + "§7/§e" + pages,
                "§7Tổng §f" + tickets.size() + " loại vé",
                "§7Số dư: §e" + balance + " Point"));
        inv.setItem(48, item(Items.CHEST, "§b/khorank", "§7Kho rank + rank tự tạo"));
        inv.setItem(50, item(Items.BARRIER, "§cĐóng", "§7Thoát giao diện"));
        actions.put(45, sp -> openTickets(sp, Math.max(1, p - 1)));
        actions.put(53, sp -> openTickets(sp, Math.min(pages, p + 1)));
        actions.put(48, sp -> com.rankquest.rank.RankGui.openStorage(sp));
        actions.put(50, ServerPlayer::closeContainer);
        openMenu(player, inv, actions, "§d§l✉ VÉ TẠO RANK §8- §7" + tickets.size() + " loại");
    }

    private static void openConfirm(ServerPlayer player, RankShopApi api, TicketDef def, int backPage) {
        SimpleContainer inv = new SimpleContainer(27);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        String name = player.getName().getString();
        int balance = RankQuestAPI.economy().balanceSync(name);
        ItemStack preview = TicketItems.of(def);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.literal("§7Giá: §e" + def.price() + " Point"));
        lore.add(Component.literal("§7Số dư: §e" + balance + " Point"));
        lore.add(Component.literal(""));
        lore.add(Component.literal("§7Sau khi mua: vé vào túi, chuột phải để đặt tên"));
        preview.set(DataComponents.LORE, new ItemLore(lore));
        inv.setItem(13, preview);
        inv.setItem(11, item(Items.LIME_CONCRETE, "§a✔ Mua vé này",
                "§7Trừ §e" + def.price() + " Point",
                balance >= def.price() ? "§aĐủ Point" : "§cKhông đủ Point (thiếu §e"
                        + (def.price() - balance) + "§c)"));
        inv.setItem(15, item(Items.RED_CONCRETE, "§c✘ Huỷ", "§7Quay lại danh sách vé"));

        actions.put(11, sp -> api.buyTicket(sp.getName().getString(), def.id(), 1, msg -> {
            sp.sendSystemMessage(Component.literal(msg));
            sp.displayClientMessage(Component.literal(msg), true);
            if (msg.startsWith("§a")) {
                giveTicket(sp, def);
                openTickets(sp, backPage);
            } else {
                openConfirm(sp, api, def, backPage);
            }
        }));
        actions.put(15, sp -> openTickets(sp, backPage));
        openMenu(player, inv, actions, "§e§lMua vé: " + def.name());
    }

    private static void giveTicket(ServerPlayer player, TicketDef def) {
        ItemStack stack = TicketItems.of(def);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        player.sendSystemMessage(Component.literal("§aĐã nhận §f" + def.name()
                + "§a. §7Chuột phải vào vé rồi gõ tên rank trong chat."));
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

    private static void openMenu(ServerPlayer player, SimpleContainer inv,
                                 Map<Integer, Consumer<ServerPlayer>> actions, String title) {
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new ShopMenu(syncId, playerInventory, inv, actions),
                Component.literal(title)));
    }

    private static final class ShopMenu extends ChestMenu {
        private final Map<Integer, Consumer<ServerPlayer>> actions;

        ShopMenu(int syncId, net.minecraft.world.entity.player.Inventory playerInventory,
                 net.minecraft.world.Container container, Map<Integer, Consumer<ServerPlayer>> actions) {
            super(typeFor(container.getContainerSize()), syncId, playerInventory, container,
                    container.getContainerSize() / 9);
            this.actions = actions;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType,
                            net.minecraft.world.entity.player.Player player) {
            if (player instanceof ServerPlayer serverPlayer) {
                Consumer<ServerPlayer> action = actions.get(slotId);
                if (action != null) {
                    action.accept(serverPlayer);
                }
            }
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }
    }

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
