package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public final class NormalShopCategory implements ShopCategory {
    @Override
    public String id() {
        return "normal-shop";
    }

    @Override
    public String title() {
        return "Cửa hàng vật phẩm";
    }

    @Override
    public String icon() {
        return "EMERALD";
    }

    @Override
    public List<String> lore() {
        return List.of("§7Mua vật phẩm bằng Point",
                "§7Giá thập phân chính xác",
                "§7Bán bằng §f/sell§7 / §f/sellgui");
    }

    @Override
    public String permission() {
        return null;
    }

    @Override
    public boolean available() {
        return ShopModule.sellConfig() != null;
    }

    @Override
    public void open(ServerPlayer player) {
        NormalShopGui.open(player, 1);
    }

    @Override
    public String command() {
        return null;
    }
}
