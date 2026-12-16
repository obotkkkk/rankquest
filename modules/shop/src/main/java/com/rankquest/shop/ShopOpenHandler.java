package com.rankquest.shop;

import net.minecraft.server.level.ServerPlayer;

/**
 * Callback được gọi khi người chơi bấm vào Shop đã đăng ký trong /shopgui.
 * Handler luôn được gọi trên server thread và mọi lỗi đều được bắt trong ShopHubGui.
 */
@FunctionalInterface
public interface ShopOpenHandler {

    void open(ServerPlayer player);
}
