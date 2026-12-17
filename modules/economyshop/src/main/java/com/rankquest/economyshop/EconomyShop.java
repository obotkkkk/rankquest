package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;

import java.nio.file.Path;

/** Trạng thái dùng chung của module: cấu hình shop đang hoạt động. */
public final class EconomyShop {
    private static volatile EconomyShopConfig config;

    private EconomyShop() {
    }

    public static EconomyShopConfig config() {
        EconomyShopConfig current = config;
        if (current == null) {
            synchronized (EconomyShop.class) {
                current = config;
                if (current == null) {
                    current = new EconomyShopConfig(configDir());
                    config = current;
                }
            }
        }
        return current;
    }

    public static synchronized boolean reload() {
        EconomyShopConfig current = config;
        if (current == null) {
            config = new EconomyShopConfig(configDir());
            return !config.isEmpty();
        }
        return current.reload();
    }

    private static Path configDir() {
        return RankQuestAPI.config().file().getParent();
    }
}
