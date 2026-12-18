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

    /**
     * Phien ban API cong khai cua Core.
     * 2: quest/rank/top/truyna. 3: them service tap trung (transaction, tax, event,
     * module, pet, player, storage, scheduler). Cac ham cu van giu nguyen.
     */
    public static final int API_VERSION = 3;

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
    private static com.rankquest.api.event.EventBus events;
    private static com.rankquest.api.module.ModuleService modules;
    private static com.rankquest.api.tax.TaxService taxes;
    private static com.rankquest.api.economy.TransactionService transactions;
    private static com.rankquest.api.economy.EconomyService economyService;
    private static com.rankquest.api.player.PlayerService players;
    private static com.rankquest.api.pet.PetService pets;
    private static com.rankquest.api.storage.StorageService storage;
    private static com.rankquest.api.scheduler.SchedulerService scheduler;
    private static com.rankquest.tax.IncomeTaxService incomeTax;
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

    /**
     * Dang ky cac service tap trung (Core goi trong onInitialize).
     * Cac module khac chi doc qua {@link #events()}, {@link #taxes()}, ...
     */
    public static void initServices(com.rankquest.api.event.EventBus eventBus,
                                    com.rankquest.api.module.ModuleService moduleService,
                                    com.rankquest.api.tax.TaxService taxService,
                                    com.rankquest.api.economy.TransactionService transactionService,
                                    com.rankquest.api.economy.EconomyService economyFacade,
                                    com.rankquest.api.player.PlayerService playerService,
                                    com.rankquest.api.pet.PetService petService,
                                    com.rankquest.api.storage.StorageService storageService,
                                    com.rankquest.api.scheduler.SchedulerService schedulerService) {
        events = eventBus;
        modules = moduleService;
        taxes = taxService;
        transactions = transactionService;
        economyService = economyFacade;
        players = playerService;
        pets = petService;
        storage = storageService;
        scheduler = schedulerService;
    }

    /** Khoi tao kem dich vu thue TNCN dinh ky (Core wire sau khi co TransactionService). */
    public static void initServices(com.rankquest.api.event.EventBus eventBus,
                                    com.rankquest.api.module.ModuleService moduleService,
                                    com.rankquest.api.tax.TaxService taxService,
                                    com.rankquest.api.economy.TransactionService transactionService,
                                    com.rankquest.api.economy.EconomyService economyFacade,
                                    com.rankquest.api.player.PlayerService playerService,
                                    com.rankquest.api.pet.PetService petService,
                                    com.rankquest.api.storage.StorageService storageService,
                                    com.rankquest.api.scheduler.SchedulerService schedulerService,
                                    com.rankquest.tax.IncomeTaxService incomeTaxService) {
        initServices(eventBus, moduleService, taxService, transactionService, economyFacade,
                playerService, petService, storageService, schedulerService);
        incomeTax = incomeTaxService;
    }

    /** Dich vu thue TNCN dinh ky (3 ngay/lan tren so du). */
    public static com.rankquest.tax.IncomeTaxService incomeTax() {
        return incomeTax;
    }

    public static void initIncomeTax(com.rankquest.tax.IncomeTaxService service) {
        incomeTax = service;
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

    /** Cac service moi da duoc Core dang ky chua (dung cho module can API v3). */
    public static boolean isServiceReady() {
        return events != null && taxes != null && transactions != null && economyService != null;
    }

    /** Ban day du cua TaxService (co them routing/modifier/TNCN) neu Core dang chay. */
    public static com.rankquest.tax.TaxManager taxManager() {
        require();
        return taxes instanceof com.rankquest.tax.TaxManager manager ? manager : null;
    }

    public static com.rankquest.api.event.EventBus events() {
        require();
        if (events == null) {
            throw new IllegalStateException("RankQuest Core event bus chua san sang");
        }
        return events;
    }

    public static com.rankquest.api.tax.TaxService taxes() {
        require();
        if (taxes == null) {
            throw new IllegalStateException("RankQuest Core TaxService chua san sang");
        }
        return taxes;
    }

    public static com.rankquest.api.economy.TransactionService transactions() {
        require();
        if (transactions == null) {
            throw new IllegalStateException("RankQuest Core TransactionService chua san sang");
        }
        return transactions;
    }

    public static com.rankquest.api.economy.EconomyService economyService() {
        require();
        if (economyService == null) {
            throw new IllegalStateException("RankQuest Core EconomyService chua san sang");
        }
        return economyService;
    }

    public static com.rankquest.api.module.ModuleService modules() {
        require();
        if (modules == null) {
            throw new IllegalStateException("RankQuest Core ModuleService chua san sang");
        }
        return modules;
    }

    public static com.rankquest.api.player.PlayerService players() {
        require();
        if (players == null) {
            throw new IllegalStateException("RankQuest Core PlayerService chua san sang");
        }
        return players;
    }

    public static com.rankquest.api.pet.PetService pets() {
        require();
        if (pets == null) {
            throw new IllegalStateException("RankQuest Core PetService chua san sang");
        }
        return pets;
    }

    public static com.rankquest.api.storage.StorageService storage() {
        require();
        if (storage == null) {
            throw new IllegalStateException("RankQuest Core StorageService chua san sang");
        }
        return storage;
    }

    public static com.rankquest.api.scheduler.SchedulerService scheduler() {
        require();
        if (scheduler == null) {
            throw new IllegalStateException("RankQuest Core SchedulerService chua san sang");
        }
        return scheduler;
    }

    /**
     * Bao dam Core da khoi tao. Fabric goi entrypoint theo thu tu mod, khong phai mod nao cung
     * chac chan chay sau rankquest-core; module goi API som se tu kich hoat khoi tao Core
     * (idempotent) thay vi no ra loi "chua khoi tao".
     */
    private static void require() {
        if (!isReady()) {
            com.rankquest.RankQuestMod.bootstrap();
        }
        if (!isReady()) {
            throw new IllegalStateException("RankQuest core chua khoi tao (thieu jar rankquest-core?)");
        }
    }
}
