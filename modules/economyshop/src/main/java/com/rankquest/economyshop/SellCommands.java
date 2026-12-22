package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Các lệnh bán: /sell, /sellhand, /sellall. Toàn bộ giá lấy từ
 * {@code economyshop/shop.json} qua {@link EconomyShop#config()}; không đọc
 * file giá bán cũ của module shop. Mọi giao dịch dùng chung khóa theo người chơi.
 *
 * <p>{@code /sellall} chỉ bán mọi stack cùng loại với vật phẩm đang cầm trên tay chính,
 * không bán sạch cả túi.</p>
 */
public final class SellCommands {
    public static final String REASON_SELL = "shop.sell.eco";
    public static final String REASON_BUY = "shop.buy.eco";
    public static final String REASON_REFUND = "shop.refund.eco";

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private SellCommands() {
    }

    // ---------------- /sell ----------------

    public static void sellHeld(ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            player.sendSystemMessage(Component.literal("§cHãy cầm vật phẩm cần bán trên tay."));
            return;
        }
        String name = player.getName().getString();
        if (!ShopLocks.tryLock(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        boolean handedOff = false;
        try {
            EconomyShopConfig config = EconomyShop.config();
            ItemStack original = held.copy();
            if (SellSupport.isShulker(held)) {
                ShulkerSellEngine.Plan plan = new ShulkerSellEngine(config).plan(held);
                if (!plan.valid()) {
                    player.sendSystemMessage(Component.literal("§c" + plan.error()));
                    return;
                }
                if (!plan.hasSale()) {
                    player.sendSystemMessage(Component.literal(
                            "§cShulker box không chứa vật phẩm có giá bán."));
                    return;
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                player.getInventory().setChanged();
                List<ItemStack> failure = List.of(original);
                List<ItemStack> success = new ArrayList<>();
                if (plan.updatedShulker() != null && !plan.updatedShulker().isEmpty()) {
                    success.add(plan.updatedShulker());
                }
                String idem = "shop.sell.eco:" + NameKey.of(name) + ":shulker:"
                        + UUID.randomUUID();
                handedOff = scheduleCredit(player, plan.total(), plan.soldCount(),
                        "shulker " + SellSupport.registryId(original), failure, success, idem);
                if (handedOff) {
                    ShopPricing.onSell(plan.soldByItem()); // shulker: từng loại item bên trong
                }
                if (!handedOff) {
                    SellSupport.returnOrDrop(player, original);
                    player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
                }
                return;
            }
            SellEngine.Plan handPlan = planHeld(config, held);
            if (handPlan.soldCount() == 0) {
                player.sendSystemMessage(Component.literal("§cVật phẩm này không có giá bán."));
                return;
            }
            int count = handPlan.soldCount();
            BigDecimal total = handPlan.total();
            ItemStack removed = held.copy();
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.getInventory().setChanged();
            String idem = "shop.sell.eco:" + NameKey.of(name) + ":hand:"
                    + count + ":" + UUID.randomUUID();
            handedOff = scheduleCredit(player, total, count,
                    SellSupport.registryId(removed) + " x" + count,
                    List.of(removed), List.of(), idem);
            if (handedOff) {
                ShopPricing.onSell(SellSupport.registryId(removed), count);
            }
            if (!handedOff) {
                SellSupport.returnOrDrop(player, removed);
                player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
            }
        } finally {
            if (!handedOff) {
                ShopLocks.unlock(name);
            }
        }
    }

    /** Kế hoạch bán vật phẩm đang cầm (/sell, /sellhand): đọc giá từ EconomyShopConfig. */
    static SellEngine.Plan planHeld(EconomyShopConfig config, ItemStack held) {
        if (held == null || held.isEmpty() || config == null) {
            return new SellEngine.Plan(BigDecimal.ZERO, 0);
        }
        BigDecimal price = config.sellPriceForClean(held);
        if (price == null || price.signum() <= 0) {
            return new SellEngine.Plan(BigDecimal.ZERO, 0);
        }
        int count = held.getCount();
        BigDecimal total = price.multiply(BigDecimal.valueOf(count));
        return new SellEngine.Plan(total.stripTrailingZeros(), count);
    }

    // ---------------- /sellall ----------------

    /** Ket qua chon loai vat pham cho /sellall: id can ban hoac thong bao loi. */
    public record SellAllChoice(String itemId, String error) {
        static SellAllChoice fail(String error) {
            return new SellAllChoice(null, error);
        }
    }

    /**
     * Chon loai vat pham ma /sellall se ban: dung registry id cua vat pham dang cam.
     * Tay trong hoac vat pham khong ban duoc -> loi, khong ban gi.
     */
    static SellAllChoice selectSellAll(EconomyShopConfig config, ItemStack held) {
        if (held == null || held.isEmpty()) {
            return SellAllChoice.fail(
                    "§cTay chính đang trống - hãy cầm vật phẩm cần bán rồi gõ /sellall.");
        }
        if (config == null) {
            return SellAllChoice.fail("§cCấu hình cửa hàng chưa sẵn sàng.");
        }
        if (!SellSupport.isShulker(held) && config.sellPriceForClean(held) == null) {
            return SellAllChoice.fail("§cVật phẩm đang cầm không có giá bán: "
                    + SellSupport.registryId(held) + ". Không bán gì cả.");
        }
        String id = SellSupport.registryId(held);
        if (id == null || id.isBlank()) {
            return SellAllChoice.fail("§cKhông xác định được loại vật phẩm đang cầm.");
        }
        return new SellAllChoice(id, null);
    }

    /**
     * /sellall chỉ bán TOÀN BỘ vật phẩm cùng loại (cùng registry id) với vật phẩm đang cầm
     * trên tay chính. Không còn chế độ bán sạch cả túi: tay trống hoặc vật phẩm không bán
     * được thì báo lỗi và không bán gì.
     */
    public static void sellAll(ServerPlayer player, String target) {
        EconomyShopConfig config = EconomyShop.config();
        String normalized = target == null ? "" : target.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.isEmpty() && !normalized.equals("hand") && !normalized.equals("held")) {
            player.sendSystemMessage(Component.literal("§c/sellall chỉ bán loại vật phẩm đang cầm trên tay. "
                    + "Hãy cầm món đồ cần bán rồi gõ /sellall."));
            return;
        }
        SellAllChoice choice = selectSellAll(config, player.getMainHandItem());
        if (choice.error() != null) {
            player.sendSystemMessage(Component.literal(choice.error()));
            return;
        }
        String targetItemId = choice.itemId();

        String name = player.getName().getString();
        if (!ShopLocks.tryLock(player)) {
            player.sendSystemMessage(Component.literal("§eGiao dịch đang được xử lý, vui lòng chờ."));
            return;
        }
        boolean handedOff = false;
        try {
            var inventory = player.getInventory();
            var items = inventory.getNonEquipmentItems();
            ShulkerSellEngine shulkerEngine = new ShulkerSellEngine(config);
            List<ItemStack> failureBuffer = new ArrayList<>();
            List<ItemStack> successReturn = new ArrayList<>();
            BigDecimal total = BigDecimal.ZERO;
            int sold = 0;

            for (int i = 0; i < items.size(); i++) {
                ItemStack stack = items.get(i);
                if (stack.isEmpty()) continue;
                String id = SellSupport.registryId(stack);
                if (!targetItemId.equals(id)) continue;

                if (SellSupport.isShulker(stack)) {
                    ShulkerSellEngine.Plan plan = shulkerEngine.plan(stack);
                    if (plan.hasSale()) {
                        failureBuffer.add(stack.copy());
                        if (plan.updatedShulker() != null && !plan.updatedShulker().isEmpty()) {
                            successReturn.add(plan.updatedShulker());
                        }
                        total = total.add(plan.total());
                        sold += plan.soldCount();
                        items.set(i, ItemStack.EMPTY);
                    }
                    continue;
                }
                BigDecimal price = config.sellPriceForClean(stack);
                if (price != null && price.signum() > 0) {
                    int count = stack.getCount();
                    failureBuffer.add(stack.copy());
                    total = total.add(price.multiply(BigDecimal.valueOf(count)));
                    sold += count;
                    items.set(i, ItemStack.EMPTY);
                }
            }
            if (sold == 0) {
                player.sendSystemMessage(Component.literal(
                        "§cKhông có vật phẩm nào cùng loại bán được trong túi."));
                return;
            }
            inventory.setChanged();
            String idem = "shop.sell.eco:" + NameKey.of(name) + ":all:"
                    + sold + ":" + UUID.randomUUID();
            handedOff = scheduleCredit(player, total, sold,
                    "sellall(" + targetItemId + ")", failureBuffer, successReturn, idem);
            if (handedOff) {
                ShopPricing.onSell(targetItemId, sold);
            }
            if (!handedOff) {
                SellSupport.returnBuffer(player, failureBuffer);
                player.sendSystemMessage(Component.literal("§cHệ thống kinh tế chưa sẵn sàng."));
            }
        } finally {
            if (!handedOff) {
                ShopLocks.unlock(name);
            }
        }
    }

    // ---------------- giao dịch chung ----------------

    private static boolean scheduleCredit(ServerPlayer player, BigDecimal total, int soldCount,
                                          String label, List<ItemStack> failureBuffer,
                                          List<ItemStack> successReturn, String idem) {
        if (!RankQuestAPI.isReady() || !RankQuestAPI.database().isReady()) {
            return false;
        }
        String name = player.getName().getString();
        // Moi giao dich bán đi qua TransactionService của Core (thuế + lịch sử + idempotency).
        ShopPayments.sellAsync(player, label, soldCount, total, idem, result -> {
            try {
                if (!result.ok()) {
                    SellSupport.returnBuffer(player, failureBuffer);
                    player.sendSystemMessage(Component.literal("§c" + (result.error() == null
                            ? "Giao dịch thất bại, vật phẩm đã được trả lại."
                            : result.error())));
                    return;
                }
                if (successReturn != null && !successReturn.isEmpty()) {
                    SellSupport.returnBuffer(player, successReturn);
                }
                RankQuestAPI.database().audit(name, REASON_SELL, label,
                        "total=" + total.toPlainString()
                                + " tax=" + result.taxAmount().toPlainString()
                                + " idem=" + idem, "OK");
                String message = "§aĐã bán §e" + soldCount + "§a vật phẩm được §e"
                        + PointAmount.format(result.receivedBySeller()) + " Point";
                if (result.taxAmount().signum() > 0) {
                    message = message + " §7(đã trừ thuế §c"
                            + PointAmount.format(result.taxAmount()) + " Point§7";
                    if (result.taxReduced()) {
                        message = message + "§7, Pet giảm §a"
                                + PointAmount.format(result.taxReduction()) + " Point§7";
                    }
                    message = message + ")";
                }
                player.sendSystemMessage(Component.literal(message));
            } finally {
                ShopLocks.unlock(name);
            }
        });
        return true;
    }
}
