package com.rankquest.shop;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Các Shop có sẵn trong module rankquest-shop. */
final class BuiltInShops {
    private BuiltInShops() {
    }

    static ShopEntry vipEntry() {
        return new ShopEntry(
                ShopRegistry.VIP_SHOP_ID,
                "§d§lShop VIP",
                () -> new ItemStack(Items.NETHER_STAR),
                ShopRegistry.VIP_SHOP_SLOT,
                "§7Bán vé tạo rank riêng\n§7Mua rank tự tạo bằng Point",
                player -> VipRankShop.open(player, 1));
    }
}
