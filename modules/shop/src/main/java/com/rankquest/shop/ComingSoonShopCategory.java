package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public final class ComingSoonShopCategory implements ShopCategory {
    @Override
    public String id() {
        return "coming-soon";
    }

    @Override
    public String title() {
        return "Sắp ra mắt";
    }

    @Override
    public String icon() {
        return "CHEST";
    }

    @Override
    public List<String> lore() {
        return List.of("§7Cửa hàng mới",
                "§eSắp ra mắt");
    }

    @Override
    public String permission() {
        return null;
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public void open(ServerPlayer player) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "§eCửa hàng này đang phát triển. §7Sắp ra mắt!"));
    }

    @Override
    public String command() {
        return null;
    }
}
