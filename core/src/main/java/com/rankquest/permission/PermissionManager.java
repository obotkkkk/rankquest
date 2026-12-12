package com.rankquest.permission;

import com.rankquest.config.ConfigManager;
import com.rankquest.util.NameKey;

/**
 * Kiem tra quyen server-side. OP khong tu dong la admin RankQuest (SPEC.md luat I3).
 * Console luon duoc phep (goi #isConsole* tu command source).
 */
public final class PermissionManager {

    private final ConfigManager config;

    public PermissionManager(ConfigManager config) {
        this.config = config;
    }

    /** Admin RankQuest: ten nam trong admin.ten_admin (khong phan biet hoa/thuong). */
    public boolean isAdmin(String playerName) {
        if (!NameKey.isValid(playerName)) {
            return false;
        }
        return config.isAdminName(playerName);
    }

    /** Console coi nhu admin cap cao nhat. */
    public boolean isAdminOrConsole(String playerName, boolean isConsole) {
        return isConsole || isAdmin(playerName);
    }

    public boolean isBot(String playerName) {
        return NameKey.isValid(playerName) && config.isBotName(playerName);
    }

    /** Bot khong duoc tham gia quest / TOP / nhan thuong. */
    public boolean canParticipate(String playerName) {
        return NameKey.isValid(playerName) && !isBot(playerName);
    }
}
