package com.rankquest.auctionhouse;

import com.rankquest.gui.CoreMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * GUI Auction House 6x9 (54 slot) theo CoreMenu pattern (read-only + slot action).
 *
 * <pre>
 * Row 0 (0-8)   : [info] [search] [sort] [mine] [history] [collect] [sell help] [refresh] [close]
 * Row 1-4 (9-44): lưới listing (page_size item) — click = GUI xác nhận mua
 * Row 5 (45-53) : [prev] [trang x/y] [next] ... [pane]
 * </pre>
 */
public final class AhGui {

    public enum View { BROWSE, MY_LISTINGS, HISTORY, COLLECT }

    /** Trạng thái GUI theo người chơi (giữ search + sort khi chuyển trang). */
    public static final class Session {
        public View view = View.BROWSE;
        public String query = "";
        public AhRepository.Sort sort = AhRepository.Sort.NEWEST;
        public int page = 0;
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private AhGui() {}

    public static Session session(ServerPlayer player) {
        return SESSIONS.computeIfAbsent(player.getUUID(), k -> new Session());
    }

    public static void clear(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
    }

    // ================= Icon helpers =================

    private static ItemStack icon(Item item, String name, String... lore) {
        return com.rankquest.gui.CoreGui.button(item, name, lore);
    }

    private static final int PAGE_SLOTS_START = 9;
    private static final int PAGE_SLOTS_END = 45; // exclusive

    // ================= GUI chính =================

    public static void open(ServerPlayer player) {
        open(player, session(player));
    }

    public static void open(ServerPlayer player, Session s) {
        AhManager manager = AuctionHouseMod.manager();
        if (manager == null) return;
        manager.reconcileAsync(); // expire trước khi render

        SimpleContainer container = new SimpleContainer(54);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        int pageSize = PAGE_SLOTS_END - PAGE_SLOTS_START;

        // ---- Row 0: toolbar ----
        container.setItem(0, icon(Items.NETHER_STAR, "§6⚔ Auction House",
                "§7Chợ người chơi - mua bán bằng Point",
                "§7Thuế + phân bổ theo hệ thống server"));
        container.setItem(1, icon(Items.SPYGLASS, "§e🔍 Tìm kiếm",
                "§7Hiện tại: §f" + (s.query.isBlank() ? "(tất cả)" : s.query),
                "§7Click rồi gõ §f/ah search <từ khóa>"));
        actions.put(1, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                s.query = "";
                p.closeContainer();
                p.sendSystemMessage(Component.literal(
                        "§eGõ §f/ah search <từ khóa> §eđể tìm theo tên vật phẩm / người bán."));
            }
        });
        container.setItem(2, icon(Items.COMPARATOR, "§b⇅ Sắp xếp",
                "§7Hiện tại: §f" + sortLabel(s.sort),
                "§7Click để đổi kiểu sắp xếp"));
        actions.put(2, (p, b, t) -> {
            if (t == ClickType.PICKUP) {
                AhRepository.Sort[] all = AhRepository.Sort.values();
                s.sort = all[(s.sort.ordinal() + 1) % all.length];
                open(p, s);
            }
        });
        container.setItem(3, icon(Items.CHEST, "§6📦 Vật phẩm của tôi",
                "§7Listing đang bán + huỷ bán"));
        actions.put(3, (p, b, t) -> { if (t == ClickType.PICKUP) { s.view = View.MY_LISTINGS; s.page = 0; open(p, s); } });
        container.setItem(4, icon(Items.BOOK, "§b📜 Lịch sử giao dịch",
                "§7Mua / bán gần đây của bạn"));
        actions.put(4, (p, b, t) -> { if (t == ClickType.PICKUP) { s.view = View.HISTORY; s.page = 0; open(p, s); } });
        container.setItem(5, icon(Items.BUNDLE, "§a📥 Kho chờ nhận",
                "§7Vật phẩm hết hạn / bị huỷ / túi đầy"));
        actions.put(5, (p, b, t) -> { if (t == ClickType.PICKUP) { s.view = View.COLLECT; s.page = 0; open(p, s); } });
        container.setItem(6, icon(Items.WRITABLE_BOOK, "§e✥ Đăng bán",
                "§7Cầm vật phẩm rồi gõ:",
                "§f/ah sell <giá> [số lượng]",
                "§7Ví dụ: §f/ah sell 4.2k"));
        container.setItem(7, icon(Items.SUNFLOWER, "§a⟳ Làm mới"));
        actions.put(7, (p, b, t) -> { if (t == ClickType.PICKUP) open(p, s); });
        container.setItem(8, icon(Items.BARRIER, "§c✖ Đóng"));
        actions.put(8, (p, b, t) -> { if (t == ClickType.PICKUP) p.closeContainer(); });

        // ---- Grid theo view ----
        switch (s.view) {
            case BROWSE -> renderBrowse(player, container, actions, s, pageSize);
            case MY_LISTINGS -> renderMyListings(player, container, actions, s, pageSize);
            case HISTORY -> renderHistory(player, container, actions, s, pageSize);
            case COLLECT -> renderCollect(player, container, actions, s, pageSize);
        }

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, pi, ctx) -> new CoreMenu(syncId, pi, container, 6, player.getUUID(), actions),
                Component.literal(viewTitle(s))));
    }

    private static String viewTitle(Session s) {
        return switch (s.view) {
            case MY_LISTINGS -> "§6📦 Vật phẩm của tôi";
            case HISTORY -> "§b📜 Lịch sử";
            case COLLECT -> "§a📥 Kho chờ nhận";
            default -> "§6⚔ Auction House" + (s.query.isBlank() ? "" : " §7(§f" + s.query + "§7)");
        };
    }

    private static String sortLabel(AhRepository.Sort sort) {
        return switch (sort) {
            case NEWEST -> "Mới đăng";
            case PRICE_ASC -> "Giá ↑ thấp→cao";
            case PRICE_DESC -> "Giá ↓ cao→thấp";
            case EXPIRING -> "Sắp hết hạn";
            case QUANTITY_DESC -> "Số lượng nhiều nhất";
        };
    }

    // ================= Renderers =================

    private static void renderBrowse(ServerPlayer player, SimpleContainer container,
                                     Map<Integer, CoreMenu.SlotAction> actions, Session s, int pageSize) {
        List<AhRepository.Listing> items = AuctionHouseMod.manager().browseSync(
                s.query, s.sort, s.page * pageSize, pageSize);
        for (int i = 0; i < items.size() && i < pageSize; i++) {
            AhRepository.Listing l = items.get(i);
            int slot = PAGE_SLOTS_START + i;
            container.setItem(slot, listingIcon(l));
            actions.put(slot, (p, b, t) -> {
                if (t == ClickType.PICKUP) openConfirm(p, l.listingId());
            });
        }
        renderFooter(player, container, actions, s, Math.max(1, (items.size() + pageSize - 1) / pageSize));
    }

    private static void renderMyListings(ServerPlayer player, SimpleContainer container,
                                         Map<Integer, CoreMenu.SlotAction> actions, Session s, int pageSize) {
        List<AhRepository.Listing> items = AuctionHouseMod.manager().myListingsSync(player.getUUID());
        int shown = 0;
        for (int i = s.page * pageSize; i < items.size() && shown < pageSize; i++, shown++) {
            AhRepository.Listing l = items.get(i);
            int slot = PAGE_SLOTS_START + shown;
            container.setItem(slot, listingIcon(l, "§eClick phải để huỷ bán"));
            actions.put(slot, (p, b, t) -> {
                if (t == ClickType.PICKUP && b == 1) { // chuột phải = huỷ
                    var op = AuctionHouseMod.manager().cancel(p, l.listingId());
                    p.sendSystemMessage(Component.literal(op.kind() == AhRepository.Kind.OK
                            ? "§a" + op.message() : "§c" + op.message()));
                    open(p, s);
                }
            });
        }
        renderFooter(player, container, actions, s, Math.max(1, (items.size() + pageSize - 1) / pageSize));
    }

    private static void renderHistory(ServerPlayer player, SimpleContainer container,
                                      Map<Integer, CoreMenu.SlotAction> actions, Session s, int pageSize) {
        List<AhRepository.TxRow> rows = AuctionHouseMod.manager().historySync(player.getUUID(), 54);
        int shown = 0;
        for (int i = s.page * pageSize; i < rows.size() && shown < pageSize; i++, shown++) {
            AhRepository.TxRow tx = rows.get(i);
            int slot = PAGE_SLOTS_START + shown;
            boolean sold = "sold".equals(tx.status());
            container.setItem(slot, icon(sold ? Items.EMERALD : Items.PAPER,
                    "§f" + tx.itemLabel() + " x" + tx.quantity(),
                    sold ? "§aBÁN" : "§bMUA",
                    "§7Với: §f" + (sold ? tx.buyerName() : tx.sellerName()),
                    "§7Giá: §e" + tx.price().toPlainString(),
                    "§7Thuế: §e" + tx.tax().toPlainString() + " §7· Nhận: §a" + tx.net().toPlainString(),
                    "§8" + new java.util.Date(tx.createdAt()).toString()));
        }
        renderFooter(player, container, actions, s, Math.max(1, (rows.size() + pageSize - 1) / pageSize));
    }

    private static void renderCollect(ServerPlayer player, SimpleContainer container,
                                      Map<Integer, CoreMenu.SlotAction> actions, Session s, int pageSize) {
        List<AhRepository.Pending> items = AuctionHouseMod.manager().pendingSync(player.getUUID());
        int shown = 0;
        for (int i = s.page * pageSize; i < items.size() && shown < pageSize; i++, shown++) {
            AhRepository.Pending p = items.get(i);
            int slot = PAGE_SLOTS_START + shown;
            String reasonLabel = switch (p.reason()) {
                case "expired" -> "§7Hết hạn";
                case "cancelled" -> "§7Đã huỷ";
                case "removed" -> "§7Bị admin gỡ";
                case "bought" -> "§7Mua thành công";
                default -> "§7" + p.reason();
            };
            container.setItem(slot, pendingIcon(p.itemNbt(), player, reasonLabel));
            actions.put(slot, (pl, b, t) -> {
                if (t == ClickType.PICKUP) {
                    boolean delivered = AuctionHouseMod.manager().collectOne(pl, p.pendingId());
                    if (!delivered) {
                        pl.sendSystemMessage(Component.literal("§cTúi đồ đầy! Hãy chừa chỗ rồi thử lại."));
                    }
                    open(pl, s);
                }
            });
        }
        renderFooter(player, container, actions, s, Math.max(1, (items.size() + pageSize - 1) / pageSize));
    }

    private static void renderFooter(ServerPlayer player, SimpleContainer container,
                                     Map<Integer, CoreMenu.SlotAction> actions, Session s, int pageCount) {
        for (int i = 45; i < 54; i++) {
            container.setItem(i, icon(Items.GRAY_STAINED_GLASS_PANE, " "));
        }
        if (s.page > 0) {
            container.setItem(45, icon(Items.ARROW, "§e◀ Trang trước"));
            actions.put(45, (p, b, t) -> { if (t == ClickType.PICKUP) { s.page--; open(p, s); } });
        }
        container.setItem(49, icon(Items.BOOKSHELF,
                "§7Trang §f" + (s.page + 1) + "§7/§f" + pageCount,
                "§7Sắp xếp: §f" + sortLabel(s.sort)));
        if (s.page < pageCount - 1) {
            container.setItem(53, icon(Items.ARROW, "§eTrang sau ▶"));
            actions.put(53, (p, b, t) -> { if (t == ClickType.PICKUP) { s.page++; open(p, s); } });
        }
    }

    // ================= GUI xác nhận mua =================

    public static void openConfirm(ServerPlayer player, String listingId) {
        AhManager manager = AuctionHouseMod.manager();
        AhRepository.Listing l = manager.findSync(listingId);
        if (l == null || !"open".equals(l.status())) {
            player.sendSystemMessage(Component.literal("§cVật phẩm không còn được bán."));
            open(player);
            return;
        }
        ItemStack preview = previewStack(l, player);

        SimpleContainer container = new SimpleContainer(27);
        Map<Integer, CoreMenu.SlotAction> actions = new HashMap<>();
        for (int i = 0; i < 27; i++) container.setItem(i, icon(Items.GRAY_STAINED_GLASS_PANE, " "));
        container.setItem(11, preview);
        container.setItem(13, icon(Items.PAPER, "§eXác nhận mua",
                "§7Người bán: §f" + l.sellerName(),
                "§7Số lượng: §f" + l.quantity(),
                "§7Giá: §e" + l.price().toPlainString() + " Point",
                "§7Hết hạn sau: §f" + humanTime(l.expiresAt() - System.currentTimeMillis())));
        container.setItem(15, icon(Items.LIME_DYE, "§a✔ XÁC NHẬN MUA"));
        actions.put(15, (p, b, t) -> {
            if (t != ClickType.PICKUP) return;
            p.closeContainer();
            AuctionHouseMod.manager().buy(p, listingId, outcome -> {
                p.sendSystemMessage(Component.literal(outcome.message()));
                if (outcome.ok() && outcome.notifySeller()) {
                    var server = p.level().getServer();
                    var seller = server == null ? null : server.getPlayerList().getPlayerByName(outcome.sellerName());
                    if (seller != null) {
                        seller.sendSystemMessage(Component.literal("§a💰 " + p.getName().getString()
                                + " §ađã mua §f" + outcome.itemLabel() + " §acủa bạn với §e"
                                + outcome.price().toPlainString() + " Point§a."));
                    }
                }
            });
        });
        container.setItem(17, icon(Items.RED_DYE, "§c✖ Huỷ"));
        actions.put(17, (p, b, t) -> { if (t == ClickType.PICKUP) { p.closeContainer(); open(p); } });

        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                (syncId, pi, ctx) -> new CoreMenu(syncId, pi, container, 3, player.getUUID(), actions),
                Component.literal("§eXác nhận mua")));
    }

    // ================= Icon builders =================

    private static ItemStack listingIcon(AhRepository.Listing l) {
        return listingIcon(l, "§eClick để mua");
    }

    private static ItemStack listingIcon(AhRepository.Listing l, String hint) {
        ItemStack stack = previewStack(l, null);
        var lore = new java.util.ArrayList<Component>();
        lore.add(Component.literal("§7Người bán: §f" + l.sellerName()));
        lore.add(Component.literal("§7Giá: §e" + l.price().toPlainString() + " Point"));
        lore.add(Component.literal("§7Còn lại: §f" + humanTime(l.expiresAt() - System.currentTimeMillis())));
        lore.add(Component.literal(hint));
        appendExistingLore(stack, lore);
        return withLore(stack, lore);
    }

    private static ItemStack previewStack(AhRepository.Listing l, ServerPlayer player) {
        try {
            var access = player != null ? player.registryAccess() : AuctionHouseMod.registryAccess();
            if (access == null) return icon(Items.BARRIER, "§c" + l.itemLabel());
            ItemStack stack = AhSerializer.decode(l.itemNbt(), access);
            return stack.isEmpty() ? icon(Items.BARRIER, "§c" + l.itemLabel()) : stack;
        } catch (Exception e) {
            return icon(Items.BARRIER, "§c" + l.itemLabel());
        }
    }

    private static ItemStack pendingIcon(String itemNbt, ServerPlayer player, String reasonLabel) {
        try {
            ItemStack stack = AhSerializer.decode(itemNbt, player.registryAccess());
            if (!stack.isEmpty()) {
                var lore = new java.util.ArrayList<Component>();
                lore.add(Component.literal(reasonLabel));
                lore.add(Component.literal("§eClick để nhận"));
                appendExistingLore(stack, lore);
                return withLore(stack, lore);
            }
        } catch (Exception ignored) {
        }
        return icon(Items.BARRIER, "§cVật phẩm lỗi", reasonLabel);
    }

    private static void appendExistingLore(ItemStack stack, java.util.List<Component> lore) {
        var existing = stack.get(net.minecraft.core.component.DataComponents.LORE);
        if (existing != null) {
            lore.addAll(existing.lines());
        }
    }

    private static ItemStack withLore(ItemStack stack, java.util.List<Component> lore) {
        stack.set(net.minecraft.core.component.DataComponents.LORE,
                new net.minecraft.world.item.component.ItemLore(lore));
        return stack;
    }

    private static String humanTime(long millis) {
        if (millis <= 0) return "đã hết hạn";
        long minutes = millis / 60_000;
        if (minutes < 60) return minutes + " phút";
        long hours = minutes / 60;
        if (hours < 48) return hours + " giờ";
        return (hours / 24) + " ngày";
    }
}
