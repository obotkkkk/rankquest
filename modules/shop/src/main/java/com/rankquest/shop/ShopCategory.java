package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;

public interface ShopCategory {
    String id();

    String title();

    String icon();

    List<String> lore();

    String permission();

    boolean available();

    void open(ServerPlayer player);

    String command();
}
