package com.rankquest.economyshop;

import com.rankquest.util.NameKey;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Một khóa theo người chơi cho mọi giao dịch mua/bán của module. */
public final class ShopLocks {
    private static final Set<String> LOCKS = ConcurrentHashMap.newKeySet();

    private ShopLocks() {
    }

    public static boolean tryLock(ServerPlayer player) {
        return player != null && tryLock(player.getName().getString());
    }

    public static boolean tryLock(String playerName) {
        String key = NameKey.of(playerName);
        return !key.isEmpty() && LOCKS.add(key);
    }

    public static void unlock(ServerPlayer player) {
        if (player != null) {
            unlock(player.getName().getString());
        }
    }

    public static void unlock(String playerName) {
        String key = NameKey.of(playerName);
        if (!key.isEmpty()) {
            LOCKS.remove(key);
        }
    }
}
