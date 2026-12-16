package com.rankquest.shop;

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
     * Đăng ký Shop VIP nội bộ đúng một lần. An toàn khi module bị reload/init lại.
     */
    public static synchronized void ensureBuiltInShops() {
        if (REGISTRY.hasShop(ShopRegistry.VIP_SHOP_ID)) {
            return;
        }
        try {
            REGISTRY.registerBuiltIn(BuiltInShops.vipEntry());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[RankQuest] Không đăng ký được Shop VIP: {}", e.getMessage());
        } catch (Throwable t) {
            LOGGER.error("[RankQuest] Lỗi khi đăng ký Shop VIP", t);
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
