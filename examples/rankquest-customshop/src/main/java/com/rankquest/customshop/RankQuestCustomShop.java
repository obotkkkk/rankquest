package com.rankquest.customshop;

import com.rankquest.shop.RankQuestShop;
import com.rankquest.shop.ShopEntry;
import com.rankquest.shop.ShopRegistry;
import net.fabricmc.api.ModInitializer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Module ví dụ: chỉ phụ thuộc API của rankquest-shop và đăng ký 1 Shop ở slot 2 (ô 3). */
public final class RankQuestCustomShop implements ModInitializer {
    public static final String SHOP_ID = "customshop";

    @Override
    public void onInitialize() {
        ShopRegistry registry = RankQuestShop.getRegistry();
        if (registry.hasShop(SHOP_ID)) {
            return; // Không đăng ký trùng nếu module bị reload/init lại.
        }
        registry.registerShop(new ShopEntry(
                SHOP_ID,
                "§a§lShop vật phẩm",
                new ItemStack(Items.EMERALD),
                2,
                "§7Mở cửa hàng vật phẩm của module customshop",
                CustomShopGui::open
        ));
    }
}
