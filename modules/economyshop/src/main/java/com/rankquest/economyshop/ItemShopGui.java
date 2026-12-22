package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.shop.ShopHubGui;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** GUI mua vật phẩm: danh mục -> danh sách vật phẩm -> chọn số lượng -> xác nhận. */
public final class ItemShopGui {
    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private static final int PER_PAGE = 28;
    private static final int CATEGORY_PER_PAGE = 21;
    private static final int MAX_AMOUNT = 2304;
    private static final int[] ITEM_SLOTS = contentSlots();
    private static final int[] CATEGORY_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34};

    private ItemShopGui() {
    }

    public static void open(ServerPlayer player) {
        openCategories(player, 1);
    }

    // ---------------- danh mục ----------------

    private static void openCategories(ServerPlayer player, int page) {
        if (player == null) {
            return;
        }
        EconomyShopConfig config = EconomyShop.config();
        List<ShopCategoryDef> categories = config.categories();
        int pages = Math.max(1, (categories.size() + CATEGORY_PER_PAGE - 1) / CATEGORY_PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);

        SimpleContainer inv = new SimpleContainer(54);
        ShopGuiUtil.fillBorder(inv);
        Map<Integer, ShopMenu.SlotAction> actions = new HashMap<>();

        int from = (p - 1) * CATEGORY_PER_PAGE;
        for (int i = 0; i < CATEGORY_PER_PAGE && from + i < categories.size(); i++) {
            ShopCategoryDef cat = categories.get(from + i);
            int slot = CATEGORY_SLOTS[i];
            Item icon = itemFromId(cat.iconItemId(), Items.CHEST);
            inv.setItem(slot, ShopGuiUtil.button(icon,
                    "§b§l" + cat.name(),
                    "§7Số vật phẩm: §f" + cat.items().size(),
                    "§7ID: §8" + cat.id(),
                    "",
                    "§aClick để xem danh mục"));
            String categoryId = cat.id();
            actions.put(slot, (sp, button, type) -> {
                if (type == ClickType.PICKUP) {
                    openCategoryItems(sp, categoryId, 1);
                }
            });
        }

        inv.setItem(45, ShopGuiUtil.button(Items.ARROW, "§e« Shop Hub", "§7Quay lại /shopgui"));
        inv.setItem(49, ShopGuiUtil.button(Items.CHEST, "§6§lCỬA HÀNG VẬT PHẨM",
                "§7Chọn danh mục để mua vật phẩm",
                "§7Trang §e" + p + "§7/§e" + pages));
        inv.setItem(53, ShopGuiUtil.button(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));
        actions.put(45, (sp, button, type) -> {
            if (type == ClickType.PICKUP) ShopHubGui.open(sp);
        });
        actions.put(53, (sp, button, type) -> {
            if (type == ClickType.PICKUP) sp.closeContainer();
        });

        if (pages > 1) {
            inv.setItem(48, ShopGuiUtil.button(Items.ARROW, "§e« Trang trước",
                    "§7Trang " + Math.max(1, p - 1) + "/" + pages));
            inv.setItem(50, ShopGuiUtil.button(Items.ARROW, "§eTrang sau »",
                    "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
            int previous = Math.max(1, p - 1);
            int next = Math.min(pages, p + 1);
            actions.put(48, (sp, button, type) -> {
                if (type == ClickType.PICKUP) openCategories(sp, previous);
            });
            actions.put(50, (sp, button, type) -> {
                if (type == ClickType.PICKUP) openCategories(sp, next);
            });
        }

        ShopGuiUtil.open(player, inv, 6, actions, "§6§l✦ CỬA HÀNG VẬT PHẨM ✦");
    }

    // ---------------- danh sách vật phẩm ----------------

    private static void openCategoryItems(ServerPlayer player, String categoryId, int page) {
        if (player == null) {
            return;
        }
        EconomyShopConfig config = EconomyShop.config();
        ShopCategoryDef category = config.category(categoryId);
        if (category == null) {
            player.sendSystemMessage(Component.literal("§cDanh mục không tồn tại: " + categoryId));
            openCategories(player, 1);
            return;
        }
        List<ShopItemDef> items = category.items();
        int pages = Math.max(1, (items.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.min(Math.max(1, page), pages);

        SimpleContainer inv = new SimpleContainer(54);
        ShopGuiUtil.fillBorder(inv);
        Map<Integer, ShopMenu.SlotAction> actions = new HashMap<>();

        int from = (p - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < items.size(); i++) {
            ShopItemDef def = items.get(from + i);
            int slot = ITEM_SLOTS[i];
            inv.setItem(slot, displayItem(def));
            actions.put(slot, (sp, button, type) -> {
                if (type == ClickType.PICKUP && button == 0) {
                    if (def.buyEnabled()) {
                        openBuy(sp, new BuyState(def.key(), 1, categoryId, p));
                    } else {
                        sp.sendSystemMessage(Component.literal("§cVật phẩm này không mua được."));
                    }
                } else if (type == ClickType.PICKUP && button == 1) {
                    quickSell(sp, def, false);
                } else if (type == ClickType.QUICK_MOVE) {
                    quickSell(sp, def, true);
                }
            });
        }

        inv.setItem(45, ShopGuiUtil.button(Items.ARROW, "§e« Trang trước",
                "§7Trang " + Math.max(1, p - 1) + "/" + pages));
        inv.setItem(53, ShopGuiUtil.button(Items.ARROW, "§eTrang sau »",
                "§7Trang " + Math.min(pages, p + 1) + "/" + pages));
        inv.setItem(48, ShopGuiUtil.button(Items.BOOK, "§e« Danh mục", "§7Quay lại danh sách danh mục"));
        inv.setItem(49, ShopGuiUtil.button(Items.CHEST, "§6§l" + category.name(),
                "§7Trang §e" + p + "§7/§e" + pages,
                "§7Tổng vật phẩm: §f" + items.size()));
        inv.setItem(50, ShopGuiUtil.button(Items.PAPER, "§7Số dư: §8đang tải...", "§7Point"));
        inv.setItem(51, ShopGuiUtil.button(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));

        actions.put(45, (sp, button, type) -> {
            if (type == ClickType.PICKUP) openCategoryItems(sp, categoryId, Math.max(1, p - 1));
        });
        actions.put(53, (sp, button, type) -> {
            if (type == ClickType.PICKUP) openCategoryItems(sp, categoryId, Math.min(pages, p + 1));
        });
        actions.put(48, (sp, button, type) -> {
            if (type == ClickType.PICKUP) openCategories(sp, 1);
        });
        actions.put(51, (sp, button, type) -> {
            if (type == ClickType.PICKUP) sp.closeContainer();
        });

        ShopMenu menu = ShopGuiUtil.open(player, inv, 6, actions,
                "§6§l" + category.name() + " §8- §7trang " + p + "/" + pages);
        updateBalance(menu, inv, 50, player);
    }

    private static ItemStack displayItem(ShopItemDef def) {
        ItemStack base;
        try {
            base = ShopStacks.create(def);
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Không tạo được vật phẩm {}: {}", def.key(), t.toString());
            return ShopGuiUtil.button(Items.BARRIER, "§cLỗi vật phẩm", "§7" + def.itemId());
        }
        List<String> lore = new ArrayList<>();
        for (Map.Entry<String, Integer> e : def.enchantments().entrySet()) {
            lore.add("§dPhù phép: §f" + ShopGuiUtil.prettyId(e.getKey()) + " "
                    + ShopGuiUtil.roman(e.getValue()));
        }
        if (def.potionId() != null) {
            lore.add("§dThuốc: §f" + ShopGuiUtil.prettyId(def.potionId()));
        }
        if (def.buyEnabled()) {
            lore.add("§7Giá mua: §e" + PointAmount.format(ShopPricing.buyPrice(def.itemId(), def.buyPrice())) + " Point");
        } else {
            lore.add("§8Không mua được");
        }
        if (def.sellEnabled()) {
            lore.add("§7Giá bán: §a" + PointAmount.format(ShopPricing.sellPrice(def.itemId(), def.sellPrice())) + " Point");
        } else {
            lore.add("§8Không bán lại");
        }
        if (def.buyEnabled()) {
            lore.add("");
            lore.add("§aClick trái §7để chọn số lượng mua");
        }
        if (def.sellEnabled()) {
            lore.add("§eClick phải §7bán 1");
            lore.add("§6Shift + Click §7bán hết");
        }
        return ShopGuiUtil.withLore(base, "§f§l" + displayName(def), lore);
    }

    private static String displayName(ShopItemDef def) {
        if (def.itemId().equals("minecraft:enchanted_book") && !def.enchantments().isEmpty()) {
            return "Sách phù phép";
        }
        if (def.potionId() != null) {
            return "Thuốc " + ShopGuiUtil.prettyId(def.itemId());
        }
        return ShopGuiUtil.prettyId(def.itemId());
    }

    // ---------------- màn mua ----------------

    private static final class BuyState {
        final String itemKey;
        int amount;
        final String categoryId;
        final int page;

        BuyState(String itemKey, int amount, String categoryId, int page) {
            this.itemKey = itemKey;
            this.amount = amount;
            this.categoryId = categoryId;
            this.page = page;
        }
    }

    private static void openBuy(ServerPlayer player, BuyState state) {
        if (player == null) {
            return;
        }
        EconomyShopConfig config = EconomyShop.config();
        ShopItemDef def = config.itemByKey(state.itemKey);
        if (def == null || !def.buyEnabled()) {
            player.sendSystemMessage(Component.literal("§cVật phẩm này không mua được."));
            openCategoryItems(player, state.categoryId, state.page);
            return;
        }
        state.amount = Math.max(1, Math.min(MAX_AMOUNT, state.amount));

        SimpleContainer inv = new SimpleContainer(27);
        ShopGuiUtil.fillPanes(inv);
        Map<Integer, ShopMenu.SlotAction> actions = new HashMap<>();

        BigDecimal total = ShopPricing.buyPrice(def.itemId(), def.buyPrice()).multiply(BigDecimal.valueOf(state.amount));
        inv.setItem(13, previewItem(def, state.amount, total));

        setQuantityButton(inv, actions, 9, "§c-64", -64, state, player);
        setQuantityButton(inv, actions, 10, "§c-16", -16, state, player);
        setQuantityButton(inv, actions, 11, "§c-1", -1, state, player);
        setQuantityButton(inv, actions, 15, "§a+1", 1, state, player);
        setQuantityButton(inv, actions, 16, "§a+16", 16, state, player);
        setQuantityButton(inv, actions, 17, "§a+64", 64, state, player);

        BigDecimal payable = ShopPayments.expectedBuyTotal(player.getName().getString(),
                def.itemId(), state.amount, total);
        BigDecimal tax = payable.subtract(total);
        List<String> confirmLore = new ArrayList<>();
        confirmLore.add("§7Tổng tiền hàng: §e" + PointAmount.format(total) + " Point");
        if (tax.signum() > 0) {
            confirmLore.add("§7Thuế: §c" + PointAmount.format(tax) + " Point");
        }
        confirmLore.add("§7Phải trả: §e" + PointAmount.format(payable) + " Point");
        confirmLore.add("§7Số lượng: §f" + state.amount);
        inv.setItem(20, ShopGuiUtil.button(Items.LIME_CONCRETE, "§a✔ Xác nhận mua",
                confirmLore.toArray(new String[0])));
        inv.setItem(24, ShopGuiUtil.button(Items.RED_CONCRETE, "§c✘ Hủy",
                "§7Quay lại danh mục"));
        inv.setItem(18, ShopGuiUtil.button(Items.ARROW, "§e« Quay lại",
                "§7Danh mục " + def.categoryId()));
        inv.setItem(26, ShopGuiUtil.button(Items.BARRIER, "§cĐóng", "§7Thoát cửa hàng"));
        inv.setItem(22, ShopGuiUtil.button(Items.PAPER, "§7Số dư: §8đang tải...", "§7Point"));

        actions.put(20, (sp, button, type) -> {
            if (type == ClickType.PICKUP) confirmBuy(sp, state);
        });
        actions.put(24, (sp, button, type) -> {
            if (type == ClickType.PICKUP) openCategoryItems(sp, state.categoryId, state.page);
        });
        actions.put(18, (sp, button, type) -> {
            if (type == ClickType.PICKUP) openCategoryItems(sp, state.categoryId, state.page);
        });
        actions.put(26, (sp, button, type) -> {
            if (type == ClickType.PICKUP) sp.closeContainer();
        });

        ShopMenu menu = ShopGuiUtil.open(player, inv, 3, actions, "§e§lMUA VẬT PHẨM");
        updateBalance(menu, inv, 22, player);
    }

    private static void setQuantityButton(SimpleContainer inv, Map<Integer, ShopMenu.SlotAction> actions,
                                          int slot, String name, int delta, BuyState state, ServerPlayer player) {
        inv.setItem(slot, ShopGuiUtil.button(
                delta < 0 ? Items.RED_STAINED_GLASS_PANE : Items.LIME_STAINED_GLASS_PANE,
                name, "§7Số lượng hiện tại: §f" + state.amount));
        actions.put(slot, (sp, button, type) -> {
            if (type != ClickType.PICKUP) return;
            state.amount = Math.max(1, Math.min(MAX_AMOUNT, state.amount + delta));
            openBuy(sp, state);
        });
    }

    private static ItemStack previewItem(ShopItemDef def, int amount, BigDecimal total) {
        ItemStack base;
        try {
            base = ShopStacks.create(def);
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Không tạo được vật phẩm {}: {}", def.key(), t.toString());
            return ShopGuiUtil.button(Items.BARRIER, "§cLỗi vật phẩm", "§7" + def.itemId());
        }
        int maxStack = Math.max(1, base.getMaxStackSize());
        ItemStack preview = base.copyWithCount(Math.min(amount, maxStack));
        List<String> lore = new ArrayList<>();
        for (Map.Entry<String, Integer> e : def.enchantments().entrySet()) {
            lore.add("§dPhù phép: §f" + ShopGuiUtil.prettyId(e.getKey()) + " "
                    + ShopGuiUtil.roman(e.getValue()));
        }
        if (def.potionId() != null) {
            lore.add("§dThuốc: §f" + ShopGuiUtil.prettyId(def.potionId()));
        }
        lore.add("§7Số lượng: §f" + amount);
        lore.add("§7Đơn giá: §e" + PointAmount.format(ShopPricing.buyPrice(def.itemId(), def.buyPrice())) + " Point");
        lore.add("§7Tổng tiền: §e" + PointAmount.format(total) + " Point");
        lore.add("§8Stack tối đa: " + maxStack);
        lore.add("");
        lore.add("§aBấm Xác nhận để mua");
        return ShopGuiUtil.withLore(preview, "§f§l" + displayName(def), lore);
    }

    private static void confirmBuy(ServerPlayer player, BuyState state) {
        String name = player.getName().getString();
        if (!ShopLocks.tryLock(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        boolean handedOff = false;
        try {
            EconomyShopConfig config = EconomyShop.config();
            ShopItemDef def = config.itemByKey(state.itemKey);
            if (def == null || !def.buyEnabled()) {
                player.sendSystemMessage(Component.literal("§cVật phẩm này không mua được."));
                return;
            }
            int amount = state.amount;
            if (amount < 1 || amount > MAX_AMOUNT) {
                player.sendSystemMessage(Component.literal("§cSố lượng không hợp lệ."));
                return;
            }
            BigDecimal total = ShopPricing.buyPrice(def.itemId(), def.buyPrice()).multiply(BigDecimal.valueOf(amount));
            ItemStack baseStack;
            try {
                baseStack = ShopStacks.create(def);
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] Không tạo được vật phẩm {} để giao: {}", def.key(), t.toString());
                player.sendSystemMessage(Component.literal("§cVật phẩm này hiện không mua được."));
                return;
            }
            if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
                player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
                return;
            }
            String idem = "shop.buy.eco:" + NameKey.of(name) + ":" + def.key() + ":"
                    + amount + ":" + UUID.randomUUID();
            handedOff = true;
            final int finalAmount = amount;
            final ShopItemDef finalDef = def;
            // Mọi giao dịch mua đi qua TransactionService của Core (thuế + lịch sử + atomic).
            ShopPayments.buyAsync(player, finalDef.itemId(), finalAmount, total, idem, result -> {
                try {
                    if (!result.ok()) {
                        player.sendSystemMessage(Component.literal(
                                "§cKhông mua được: "
                                        + (result.error() == null ? "giao dịch thất bại" : result.error())));
                        if (isOnline(player)) {
                            openBuy(player, state);
                        }
                        return;
                    }
                    if (!isOnline(player)) {
                        refundOffline(name, result.paidByBuyer(), finalDef, finalAmount, idem);
                        return;
                    }
                    boolean dropped = deliver(player, baseStack, finalAmount);
                    RankQuestAPI.database().audit(name, "shop.buy.eco",
                            finalDef.itemId() + " x" + finalAmount,
                            "total=" + total.toPlainString()
                                    + " tax=" + result.taxAmount().toPlainString()
                                    + " idem=" + idem, "OK");
                    String message = "§aĐã mua §e" + finalAmount + " §f" + displayName(finalDef)
                            + "§a với §e" + PointAmount.format(total) + " Point";
                    if (result.taxAmount().signum() > 0) {
                        message = message + " §7(thuế §c"
                                + PointAmount.format(result.taxAmount()) + " Point§7";
                        if (result.taxReduced()) {
                            message = message + "§7, Pet giảm §a"
                                    + PointAmount.format(result.taxReduction()) + " Point§7";
                        }
                        message = message + ")";
                    }
                    player.sendSystemMessage(Component.literal(message
                            + (dropped ? " §e(túi đầy, đồ rơi xuống đất)" : "")));
                    openCategoryItems(player, finalDef.categoryId(), state.page);
                } finally {
                    ShopLocks.unlock(name);
                }
            });
        } finally {
            if (!handedOff) {
                ShopLocks.unlock(name);
            }
        }
    }

    private static boolean deliver(ServerPlayer player, ItemStack base, int amount) {
        int maxStack = Math.max(1, base.getMaxStackSize());
        int remaining = amount;
        boolean dropped = false;
        while (remaining > 0) {
            int chunk = Math.min(maxStack, remaining);
            ItemStack stack = base.copyWithCount(chunk);
            if (!player.getInventory().add(stack)) {
                player.drop(stack, false);
                dropped = true;
            }
            remaining -= chunk;
        }
        return dropped;
    }

    private static void refundOffline(String name, BigDecimal charged, ShopItemDef def,
                                      int amount, String buyIdem) {
        String refundIdem = "shop.refund.eco:" + buyIdem;
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            LOGGER.error("[RankQuest] KHÔNG HOÀN ĐƯỢC Point cho {} ({} x{}, {} Point): DB chưa sẵn sàng",
                    name, def.itemId(), amount, charged.toPlainString());
            return;
        }
        ShopPayments.refundAsync(name, charged, refundIdem, refund -> {
            LOGGER.warn("[RankQuest] Người chơi {} đã thoát trước khi nhận {} x{} — hoàn {} Point ({})",
                    name, def.itemId(), amount, charged.toPlainString(),
                    refund.ok() ? "OK" : refund.error());
            RankQuestAPI.database().audit("system", "shop.refund.eco",
                    def.itemId() + " x" + amount,
                    "total=" + charged.toPlainString() + " buyId=" + buyIdem,
                    refund.ok() ? "OK" : "FAIL");
        });
    }

    private static boolean isOnline(ServerPlayer player) {
        if (player == null || player.hasDisconnected() || player.isRemoved()) {
            return false;
        }
        var server = RankQuestAPI.server();
        if (server == null) {
            return false;
        }
        return server.getPlayerList().getPlayerByName(player.getName().getString()) == player;
    }

    // ---------------- bán nhanh từ danh sách ----------------

    private static void quickSell(ServerPlayer player, ShopItemDef clicked, boolean all) {
        EconomyShopConfig config = EconomyShop.config();
        ShopItemDef def = config.itemByKey(clicked.key());
        if (def == null || !def.sellEnabled()) {
            player.sendSystemMessage(Component.literal("§cVật phẩm này không thể bán."));
            return;
        }
        String name = player.getName().getString();
        if (!ShopLocks.tryLock(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        boolean handedOff = false;
        try {
            List<ItemStack> buffer = new ArrayList<>();
            int soldCount = 0;
            var inventory = player.getInventory();
            var items = inventory.getNonEquipmentItems();
            if (all) {
                for (int i = 0; i < items.size(); i++) {
                    ItemStack stack = items.get(i);
                    if (isSellableMatch(config, def, stack)) {
                        buffer.add(stack.copy());
                        soldCount += stack.getCount();
                        items.set(i, ItemStack.EMPTY);
                    }
                }
            } else {
                for (int i = 0; i < items.size(); i++) {
                    ItemStack stack = items.get(i);
                    if (isSellableMatch(config, def, stack)) {
                        buffer.add(stack.copyWithCount(1));
                        stack.shrink(1);
                        if (stack.isEmpty()) {
                            items.set(i, ItemStack.EMPTY);
                        }
                        soldCount = 1;
                        break;
                    }
                }
            }
            if (soldCount == 0) {
                player.sendSystemMessage(Component.literal("§cTrong túi không có vật phẩm này để bán."));
                return;
            }
            inventory.setChanged();
            BigDecimal total = ShopPricing.sellPrice(def.itemId(), def.sellPrice()).multiply(BigDecimal.valueOf(soldCount));
            if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
                returnBuffer(player, buffer);
                player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
                return;
            }
            String idem = "shop.sell.eco:" + NameKey.of(name) + ":" + def.key() + ":"
                    + soldCount + ":" + UUID.randomUUID();
            handedOff = true;
            final int finalSold = soldCount;
            RankQuestAPI.database().async("economyshop.sell.quick", () -> {
                var result = RankQuestAPI.economy().addDecimalSync(
                        name, total, "shop.sell.eco", idem, name);
                var server = RankQuestAPI.server();
                if (server == null) {
                    LOGGER.error("[RankQuest] Không có server trả kết quả bán cho {}", name);
                    return;
                }
                server.execute(() -> {
                    try {
                        if (!result.ok()) {
                            returnBuffer(player, buffer);
                            player.sendSystemMessage(Component.literal(
                                    "§cGiao dịch thất bại, vật phẩm đã được trả lại."));
                            return;
                        }
                        ShopPricing.onSell(def.itemId(), finalSold); // giá giảm dần khi bán nhiều
                        RankQuestAPI.database().audit(name, "shop.sell.eco",
                                def.itemId() + " x" + finalSold,
                                "total=" + total.toPlainString() + " idem=" + idem, "OK");
                        player.sendSystemMessage(Component.literal("§aĐã bán §e" + finalSold + " §f"
                                + displayName(def) + "§a được §e" + PointAmount.format(total) + " Point"));
                    } finally {
                        ShopLocks.unlock(name);
                    }
                });
            });
        } finally {
            if (!handedOff) {
                ShopLocks.unlock(name);
            }
        }
    }

    private static boolean isSellableMatch(EconomyShopConfig config, ShopItemDef def, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (!id.equals(def.itemId())) return false;
        BigDecimal price = config.sellPriceForClean(stack);
        return price != null && price.signum() > 0;
    }

    /** Trả vật phẩm về túi; nếu người chơi đã thoát hoặc túi đầy thì drop an toàn. */
    static void returnBuffer(ServerPlayer player, List<ItemStack> buffer) {
        for (ItemStack stack : buffer) {
            if (stack == null || stack.isEmpty()) continue;
            returnOrDrop(player, stack.copy());
        }
    }

    static void returnOrDrop(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        if (isOnline(player) && player.getInventory().add(stack)) {
            return;
        }
        try {
            player.drop(stack, false);
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] KHÔNG trả được vật phẩm {} cho {}: {}",
                    stack.getItem(), player != null ? player.getName().getString() : "?", t.toString());
        }
    }

    private static void updateBalance(ShopMenu menu, SimpleContainer inv, int slot, ServerPlayer player) {
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            return;
        }
        try {
            RankQuestAPI.economy().balanceDecimalAsync(player.getName().getString(), balance -> {
                if (menu.isClosed()) return;
                inv.setItem(slot, ShopGuiUtil.button(Items.PAPER,
                        "§7Số dư: §e" + PointAmount.format(balance) + " Point",
                        "§7Dùng Point để mua vật phẩm"));
                menu.broadcastChanges();
            });
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Không đọc được số dư: {}", t.toString());
        }
    }

    private static Item itemFromId(String id, Item fallback) {
        try {
            Identifier loc = Identifier.tryParse(id);
            if (loc == null) return fallback;
            return BuiltInRegistries.ITEM.get(loc).map(Holder -> Holder.value()).orElse(fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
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
}
