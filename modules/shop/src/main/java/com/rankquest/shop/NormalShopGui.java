package com.rankquest.shop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.PointAmount;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public final class NormalShopGui {
    private static final int PER_PAGE = 28;
    private static final int[] SLOTS = contentSlots();
    private static final Set<String> PURCHASE_LOCKS = ConcurrentHashMap.newKeySet();

    private NormalShopGui() {
    }

    public static void open(ServerPlayer player, int page) {
        Map<String, java.util.List<String>> categories = ShopModule.sellConfig().categories();
        String first = categories.isEmpty() ? "" : categories.keySet().iterator().next();
        openCategory(player, first, page);
    }

    private static void openCategory(ServerPlayer player, String categoryName, int page) {
        Map<String, BigDecimal> buyPrices = ShopModule.sellConfig().buyPrices();
        Map<String, java.util.List<String>> categories = ShopModule.sellConfig().categories();
        java.util.List<String> categoryNames = new ArrayList<>(categories.keySet());
        java.util.List<String> ids = new ArrayList<>();
        for (String id : categories.getOrDefault(categoryName, java.util.List.of())) {
            if (buyPrices.containsKey(id) && itemFromId(id) != Items.BARRIER) {
                ids.add(id);
            }
        }
        if (ids.isEmpty()) {
            for (Map.Entry<String, BigDecimal> entry : buyPrices.entrySet()) {
                if (itemFromId(entry.getKey()) != Items.BARRIER) {
                    ids.add(entry.getKey());
                }
            }
        }
        int pages = Math.max(1, (ids.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);

        SimpleContainer inv = new SimpleContainer(54);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        fillBorder(inv);

        int from = (p - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < ids.size(); i++) {
            String id = ids.get(from + i);
            BigDecimal price = buyPrices.get(id);
            Item item = itemFromId(id);
            ItemStack stack = new ItemStack(item);
            stack.set(DataComponents.CUSTOM_NAME,
                    Component.literal("§f§l" + itemName(id)));
            stack.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.literal("§7Giá: §e" + PointAmount.format(price) + " Point"),
                    Component.literal("§7Số lượng: §f1"),
                    Component.literal(""),
                    Component.literal("§aClick để mua")
            )));
            int slot = SLOTS[i];
            inv.setItem(slot, stack);
            actions.put(slot, sp -> openConfirm(sp, id, price, p, categoryName));
        }

        inv.setItem(45, item(Items.ARROW, "§e« Trang trước", "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, item(Items.ARROW, "§eTrang sau »", "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(49, item(Items.BOOK, "§6Cửa hàng vật phẩm",
                "§7Trang §e" + p + "§7/§e" + pages,
                "§7Dùng §f/sell§7 hoặc §f/sellgui§7 để bán"));
        inv.setItem(48, item(Items.ARROW, "§e« Shop", "§7Quay lại /shop"));
        inv.setItem(50, item(Items.CHEST, "§b/sellgui", "§7Bán vật phẩm"));
        inv.setItem(51, item(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));

        int tabIndex = 0;
        for (String name : categoryNames) {
            int tabSlot = switch (tabIndex++) {
                case 0 -> 9;
                case 1 -> 18;
                case 2 -> 27;
                case 3 -> 36;
                default -> -1;
            };
            if (tabSlot < 0) {
                continue;
            }
            inv.setItem(tabSlot, item(name.equals(categoryName) ? Items.LIME_STAINED_GLASS_PANE
                    : Items.BLUE_STAINED_GLASS_PANE, "§b§l" + name,
                    name.equals(categoryName) ? "§aĐang xem" : "§7Click để xem"));
            actions.put(tabSlot, sp -> openCategory(sp, name, 1));
        }

        actions.put(45, sp -> openCategory(sp, categoryName, Math.max(1, p - 1)));
        actions.put(53, sp -> openCategory(sp, categoryName, Math.min(pages, p + 1)));
        actions.put(48, ShopHubGui::open);
        actions.put(50, SellGui::open);
        actions.put(51, ServerPlayer::closeContainer);

        openMenu(player, inv, actions, "§2§lSHOP VẬT PHẨM §8- §7mua bằng Point");
    }

    private static void openConfirm(ServerPlayer player, String id, BigDecimal price, int backPage,
                                    String categoryName) {
        SimpleContainer inv = new SimpleContainer(27);
        Map<Integer, Consumer<ServerPlayer>> actions = new HashMap<>();
        Item item = itemFromId(id);
        ItemStack preview = new ItemStack(item);
        preview.set(DataComponents.CUSTOM_NAME, Component.literal("§f§l" + itemName(id)));
        preview.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("§7Giá mỗi item: §e" + PointAmount.format(price) + " Point"),
                Component.literal("§7Chọn số lượng bên dưới")
        )));
        inv.setItem(13, preview);
        inv.setItem(10, item(Items.LIME_CONCRETE, "§a✔ Mua 1",
                "§7Tổng: §e" + PointAmount.format(price) + " Point"));
        inv.setItem(12, item(Items.LIME_CONCRETE, "§a✔ Mua 16",
                "§7Tổng: §e" + PointAmount.format(price.multiply(BigDecimal.valueOf(16))) + " Point"));
        inv.setItem(14, item(Items.LIME_CONCRETE, "§a✔ Mua 64",
                "§7Tổng: §e" + PointAmount.format(price.multiply(BigDecimal.valueOf(64))) + " Point"));
        inv.setItem(16, item(Items.RED_CONCRETE, "§c✘ Hủy", "§7Quay lại cửa hàng"));
        inv.setItem(26, item(Items.ARROW, "§e« Quay lại", "§7Trang " + backPage));

        actions.put(10, sp -> buy(sp, id, price, 1, backPage, categoryName));
        actions.put(12, sp -> buy(sp, id, price, 16, backPage, categoryName));
        actions.put(14, sp -> buy(sp, id, price, 64, backPage, categoryName));
        actions.put(16, sp -> openCategory(sp, categoryName, backPage));
        actions.put(26, sp -> openCategory(sp, categoryName, backPage));
        openMenu(player, inv, actions, "§e§lXÁC NHẬN MUA");
    }

    private static void buy(ServerPlayer player, String id, BigDecimal unitPrice, int amount, int backPage,
                            String categoryName) {
        String lockKey = player.getName().getString().toLowerCase(java.util.Locale.ROOT)
                + ":" + id + ":" + amount;
        if (!PURCHASE_LOCKS.add(lockKey)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(amount));
        String idem = "shop.buy:" + player.getName().getString().toLowerCase(java.util.Locale.ROOT)
                + ":" + id + ":" + amount + ":" + System.nanoTime();
        RankQuestAPI.database().async("shop.buy." + id, () -> {
            try {
                var result = RankQuestAPI.economy().subtractDecimalSync(
                        player.getName().getString(), total, "shop.buy.normal", idem,
                        player.getName().getString());
                RankQuestAPI.server().execute(() -> {
                    if (!result.ok()) {
                        player.sendSystemMessage(Component.literal("§cKhông mua được: " + result.error()));
                        openConfirm(player, id, unitPrice, backPage, categoryName);
                        return;
                    }
                    ItemStack stack = new ItemStack(itemFromId(id)).copyWithCount(amount);
                    if (!player.getInventory().add(stack)) {
                        player.drop(stack.copy(), false);
                        player.sendSystemMessage(Component.literal("§eTúi đầy, vật phẩm đã rơi xuống đất."));
                    } else {
                        player.sendSystemMessage(Component.literal("§aĐã mua §e" + amount + " §f" + itemName(id)
                                + "§a với §e" + PointAmount.format(total) + " Point"));
                    }
                    openCategory(player, categoryName, backPage);
                });
            } finally {
                PURCHASE_LOCKS.remove(lockKey);
            }
        });
    }

    private static Item itemFromId(String id) {
        try {
            Identifier location = Identifier.parse(id);
            return BuiltInRegistries.ITEM.get(location)
                    .map(reference -> reference.value())
                    .orElse(Items.BARRIER);
        } catch (RuntimeException e) {
            return Items.BARRIER;
        }
    }

    private static String itemName(String id) {
        int slash = id.indexOf(':');
        String name = slash >= 0 ? id.substring(slash + 1) : id;
        return name.replace('_', ' ');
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

    private static void fillBorder(SimpleContainer inv) {
        ItemStack dark = item(Items.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack light = item(Items.BLACK_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            boolean border = slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8;
            if (border) inv.setItem(slot, slot % 2 == 0 ? dark : light);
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
        player.openMenu(new SimpleMenuProvider(
                (syncId, playerInventory, p) -> new NormalShopMenu(syncId, playerInventory, inv, actions),
                Component.literal(title)));
    }

    private static final class NormalShopMenu extends ChestMenu {
        private final Map<Integer, Consumer<ServerPlayer>> actions;

        NormalShopMenu(int syncId, net.minecraft.world.entity.player.Inventory playerInventory,
                       net.minecraft.world.Container container,
                       Map<Integer, Consumer<ServerPlayer>> actions) {
            super(MenuType.GENERIC_9x6, syncId, playerInventory, container, 6);
            this.actions = actions;
        }

        @Override
        public void clicked(int slotId, int button, ClickType clickType,
                            net.minecraft.world.entity.player.Player player) {
            if (player instanceof ServerPlayer sp) {
                Consumer<ServerPlayer> action = actions.get(slotId);
                if (action != null) action.accept(sp);
            }
        }

        @Override
        public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player player, int index) {
            return ItemStack.EMPTY;
        }
    }
}
