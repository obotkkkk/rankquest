package com.rankquest.economyshop;

import com.rankquest.shop.ShopEntry;
import com.rankquest.shop.ShopRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

/**
 * Đăng ký 2 Shop của module vào Shop Hub của rankquest-shop.
 *
 * <p>Slot API: {@code eco-shop} = 2 (ô 3), {@code eco-sell} = 3 (ô 4).
 * Slot 4 (ô 5) để trống. Nếu slot đã bị module khác chiếm thì log lỗi rõ
 * ràng và bỏ qua, không crash, không tự chuyển sang slot khác.</p>
 */
public final class EconomyShopRegistrar {
    public static final String ITEM_SHOP_ID = "eco-shop";
    public static final int ITEM_SHOP_SLOT = 2;
    public static final String SELL_SHOP_ID = "eco-sell";
    public static final int SELL_SHOP_SLOT = 3;
    public static final int EMPTY_SLOT = 4;

    private EconomyShopRegistrar() {
    }

    /** Đăng ký idempotent: đã có ID thì bỏ qua, slot bị chiếm thì log lỗi. */
    public static void register(ShopRegistry registry, Logger logger) {
        registerEntry(registry, logger, itemShopEntry());
        registerEntry(registry, logger, sellShopEntry());
    }

    public static ShopEntry itemShopEntry() {
        return new ShopEntry(
                ITEM_SHOP_ID,
                "§a§lShop vật phẩm",
                new ItemStack(Items.CHEST),
                ITEM_SHOP_SLOT,
                "§7Mua vật phẩm theo danh mục\n§7Trả bằng Point",
                ItemShopGui::open);
    }

    public static ShopEntry sellShopEntry() {
        return new ShopEntry(
                SELL_SHOP_ID,
                "§e§lBán vật phẩm",
                new ItemStack(Items.HOPPER),
                SELL_SHOP_SLOT,
                "§7Bán đồ lấy Point\n§7Mở GUI bán (/sellgui)",
                ItemSellGui::open);
    }

    private static void registerEntry(ShopRegistry registry, Logger logger, ShopEntry entry) {
        if (registry.hasShop(entry.id())) {
            return;
        }
        var occupant = registry.getShopAtSlot(entry.slot());
        if (occupant.isPresent()) {
            logger.error("[RankQuest] Không đăng ký được shop '{}' (slot {} / ô {}): "
                            + "slot đã bị shop '{}' chiếm. Không tự chuyển slot khác.",
                    entry.id(), entry.slot(), entry.slot() + 1, occupant.get().id());
            return;
        }
        try {
            registry.registerShop(entry);
        } catch (IllegalArgumentException e) {
            logger.error("[RankQuest] Không đăng ký được shop '{}' (slot {}): {}",
                    entry.id(), entry.slot(), e.getMessage());
        }
    }
}
