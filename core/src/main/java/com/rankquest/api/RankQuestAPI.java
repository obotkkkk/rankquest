package com.rankquest.api;

import com.rankquest.config.ConfigManager;
import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.permission.PermissionManager;
import net.minecraft.server.MinecraftServer;

/**
 * Diem truy cap duy nhat cho cac module phu (quest, rank, top, gacha, cosmetic...).
 * Core khoi tao xong thi set instance o day; module khac chi doc qua RankQuestAPI.
 */
public final class RankQuestAPI {

    public static final int API_VERSION = 2;

    /** Module rank dang ky: cap / thu rank TOP cho nguoi choi. */
    public interface TopRankHook {
        String grant(String playerName, String rankId, String display, String prefix, Perks perks);

        String revoke(String playerName, String rankId);
    }

    private static volatile TopRankHook topRankHook;

    public static void setTopRankHook(TopRankHook hook) {
        topRankHook = hook;
    }

    /** Cap rank TOP (module rank chua san sang -> tra ve null). */
    public static String grantTopRank(String playerName, String rankId, String display, String prefix,
                                      Perks perks) {
        TopRankHook hook = topRankHook;
        return hook == null ? null : hook.grant(playerName, rankId, display, prefix, perks);
    }

    /** Thu rank TOP. */
    public static String revokeTopRank(String playerName, String rankId) {
        TopRankHook hook = topRankHook;
        return hook == null ? null : hook.revoke(playerName, rankId);
    }

    public static boolean hasTopRankHook() {
        return topRankHook != null;
    }

    private static ConfigManager config;
    private static PermissionManager permissions;
    private static DatabaseManager database;
    private static EconomyManager economy;
    private static ServerBankManager serverBank;
    private static volatile MinecraftServer server;
    private static java.util.function.Function<String, Perks> perkProvider;
    /** Module rank dang ky: tra ve dong "prefix (rank_id)" cua rank dang dung, null neu chua co. */
    private static java.util.function.Function<String, String> rankLineProvider;

    private RankQuestAPI() {
    }

    public static void requireApi(int min) {
        if (API_VERSION < min) {
            throw new IllegalStateException(
                    "RankQuest core API qua cu: can toi thieu " + min + ", hien tai " + API_VERSION);
        }
    }

    public static void init(ConfigManager cfg, PermissionManager perm, DatabaseManager db,
                            EconomyManager econ) {
        config = cfg;
        permissions = perm;
        database = db;
        economy = econ;
        serverBank = new ServerBankManager(db);
    }

    public static void setServer(MinecraftServer mcServer) {
        server = mcServer;
    }

    public static MinecraftServer server() {
        return server;
    }

    /** Module rank dang ky ham tra perks; quest dung ham nay de lay quyen loi. */
    public static void setPerkProvider(java.util.function.Function<String, Perks> provider) {
        perkProvider = provider;
    }

    /** Quyen loi cua rank dang dung; khong co module rank -> Perks.NONE. */
    /** Module rank dang ky ham mo ta rank dang dung (cho /me). */
    public static void setRankLineProvider(java.util.function.Function<String, String> provider) {
        rankLineProvider = provider;
    }

    /** Dong mo ta rank dang dung, null neu chua chon rank. */
    public static String rankLine(String playerName) {
        var provider = rankLineProvider;
        if (provider == null) {
            return null;
        }
        try {
            return provider.apply(playerName);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static java.util.function.Function<String, java.util.List<String>> abilityProvider;

    /** Module rank dang ky: tra ve danh sach ability cua rank dang dung. */
    public static void setAbilityProvider(java.util.function.Function<String, java.util.List<String>> provider) {
        abilityProvider = provider;
    }

    /** Danh sach ability cua rank dang dung (rong neu chua co). */
    public static java.util.List<String> abilities(String playerName) {
        var provider = abilityProvider;
        if (provider == null) {
            return java.util.List.of();
        }
        try {
            var list = provider.apply(playerName);
            return list == null ? java.util.List.of() : list;
        } catch (RuntimeException e) {
            return java.util.List.of();
        }
    }

    public static Perks perks(String playerName) {
        var provider = perkProvider;
        if (provider == null) {
            return Perks.NONE;
        }
        try {
            Perks p = provider.apply(playerName);
            return p == null ? Perks.NONE : p;
        } catch (RuntimeException e) {
            return Perks.NONE;
        }
    }

    public static ConfigManager config() {
        require();
        return config;
    }

    public static PermissionManager permissions() {
        require();
        return permissions;
    }

    public static DatabaseManager database() {
        require();
        return database;
    }

    public static EconomyManager economy() {
        require();
        return economy;
    }

    public static ServerBankManager serverBank() {
        require();
        if (serverBank == null) {
            serverBank = new ServerBankManager(database);
        }
        return serverBank;
    }

    public static boolean isReady() {
        return config != null && permissions != null && database != null && economy != null;
    }

    private static void require() {
        if (!isReady()) {
            throw new IllegalStateException("RankQuest core chua khoi tao (thieu jar rankquest-core?)");
        }
    }
}
