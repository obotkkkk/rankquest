package com.rankquest.shop;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Facade công khai của module rankquest-shop cho các module mở rộng.
 *
 * <pre>{@code
 * ShopRegistry registry = RankQuestShop.getRegistry();
 * registry.registerShop(new ShopEntry(
 *     "customshop", "Shop vật phẩm", icon, 0, "Mở cửa hàng vật phẩm",
 *     player -> CustomShopGui.open(player)));
 * }</pre>
 */
public final class RankQuestShop {
    public static final String MOD_ID = "rankquest-shop";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static final ShopRegistry REGISTRY = new ShopRegistry();

    static {
        ensureBuiltInShops();
    }

    private RankQuestShop() {
    }

    public static ShopRegistry getRegistry() {
        return REGISTRY;
    }

    public static ShopRegistry registry() {
        return REGISTRY;
    }

    /**
     * Đăng ký Set Shop Rank và Shop VIP nội bộ đúng một lần.
     * An toàn khi module bị reload/init lại.
     */
    public static synchronized void ensureBuiltInShops() {
        ensureBuiltIn("Set Shop Rank", ShopRegistry.RANK_SHOP_ID, BuiltInShops::rankEntry);
        ensureBuiltIn("Shop VIP", ShopRegistry.VIP_SHOP_ID, BuiltInShops::vipEntry);
    }

    private static void ensureBuiltIn(String label, String id,
                                      java.util.function.Supplier<ShopEntry> factory) {
        if (REGISTRY.hasShop(id)) {
            return;
        }
        try {
            REGISTRY.registerBuiltIn(factory.get());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[RankQuest] Không đăng ký được {}: {}", label, e.getMessage());
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Lỗi khi đăng ký {}", label, t);
        }
    }

    /** Điểm vào dùng chung mở thẳng GUI /rank hiện tại (Set Shop Rank). */
    public static void openRankShopGui(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (!FabricLoader.getInstance().isModLoaded("rankquest-rank")) {
            player.sendSystemMessage(Component.literal(
                    "§cSet Shop Rank hiện không khả dụng vì module rank đã tắt."));
            return;
        }
        try {
            com.rankquest.rank.RankQuestRank.openRankGui(player);
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Lỗi mở GUI /rank từ /shopgui", t);
            player.sendSystemMessage(Component.literal(
                    "§cKhông mở được Set Shop Rank lúc này."));
        }
    }

    /** Điểm vào dùng chung mở thẳng GUI mua vé/rank VIP, không qua menu trung gian. */
    public static void openVipPurchaseGui(ServerPlayer player) {
        if (player == null) {
            return;
        }
        try {
            VipRankShop.openPurchaseGui(player);
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Lỗi mở GUI mua VIP", t);
            player.sendSystemMessage(Component.literal(
                    "§cKhông mở được Shop VIP lúc này."));
        }
    }

    /** Shop VIP hiện có trong module; dùng cho test và kiểm tra dependency. */
    public static boolean vipAvailable() {
        try {
            return new VipRankShop().available();
        } catch (Throwable t) {
            return false;
        }
    }

    static ShopEntry rankEntry() {
        return BuiltInShops.rankEntry();
    }

    static ShopEntry vipEntry() {
        return BuiltInShops.vipEntry();
    }

    static void dispatchOpen(ServerPlayer player, ShopOpenHandler handler) {
        Runnable task = () -> {
            try {
                handler.open(player);
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] Shop handler lỗi cho {}", player.getName().getString(), t);
                try {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            "§cShop này đang gặp lỗi và không thể mở lúc này."));
                } catch (Throwable ignored) {
                    // Không để lỗi thông báo làm crash server.
                }
            }
        };
        var server = player.level().getServer();
        if (server != null && !server.isSameThread()) {
            server.execute(task);
        } else {
            task.run();
        }
    }
}
