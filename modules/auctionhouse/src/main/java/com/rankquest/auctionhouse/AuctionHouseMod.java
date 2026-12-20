package com.rankquest.auctionhouse;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.command.CommandRegistry;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;

/**
 * Entrypoint module rankquest-auctionhouse.
 *
 * <p>Chuyển đổi từ plugin "Auction-House" (ElaineQheart, GPL-3.0-only) sang Fabric.
 * Module này là tác phẩm phái sinh theo GPL-3.0: giữ nguyên giấy phép,
 * ghi nguồn gốc trong fabric.mod.json (license + description).</p>
 */
public final class AuctionHouseMod implements ModInitializer {

    public static final String MOD_ID = "rankquest-auctionhouse";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static AhRepository repo;
    private static AhBlacklist blacklist;
    private static AhManager manager;
    private static net.minecraft.core.RegistryAccess registryAccess;

    private static int tickCounter = 0;

    public static AhManager manager() { return manager; }
    public static AhBlacklist blacklist() { return blacklist; }
    public static net.minecraft.core.RegistryAccess registryAccess() { return registryAccess; }

    /**
     * v1.13.1: ô CUỐI của Hub /shopgui (slot 4) dành cho Đấu giá — mở GUI /ah.
     * Idempotent; slot bị chiếm thì log lỗi, không tự chuyển slot khác.
     */
    private static void registerHubEntry() {
        try {
            var registry = com.rankquest.shop.RankQuestShop.getRegistry();
            if (registry.hasShop("auction-house")) {
                return;
            }
            var occupant = registry.getShopAtSlot(4);
            if (occupant.isPresent()) {
                LOGGER.error("[AuctionHouse] không đăng ký được ô Hub (slot 4): đã bị shop '{}' chiếm.",
                        occupant.get().id());
                return;
            }
            registry.registerShop(new com.rankquest.shop.ShopEntry(
                    "auction-house",
                    "§6§lĐấu Giá",
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLD_BLOCK),
                    4,
                    "§7Mua/bán qua phiên đấu giá\n§7Lệnh: /ah",
                    com.rankquest.auctionhouse.AhGui::open));
            LOGGER.info("[AuctionHouse] đã đăng ký ô Đấu Giá vào /shopgui (slot 4).");
        } catch (Throwable t) {
            LOGGER.error("[AuctionHouse] lỗi đăng ký ô Hub: {}", t.toString(), t);
        }
    }

    @Override
    public void onInitialize() {
            com.rankquest.config.ConfigResetRegistry.register("auctionhouse", "Đấu giá (phí, cấu hình)",
                    "/rankquest/auctionhouse.json",
                    () -> net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                            .resolve("auctionhouse/auctionhouse.json"),
                    () -> AhConfig.reload());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            try {
                bootstrap(server);
                registerHubEntry();
            } catch (Throwable t) {
                LOGGER.error("[AuctionHouse] khoi dong loi: {}", t.toString(), t);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> registryAccess = null);

        // Reconcile mỗi 30s (600 tick): pending_payment timeout + expire overdue.
        // Chạy trên thread DB - không block server thread (SPEC I9).
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (manager == null || ++tickCounter % 600 != 0) {
                return;
            }
            manager.reconcileOnDbThread(server);
        });

        // Khi player join: quét listing pending kẹt (crash recovery) + expire (thread DB).
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (manager != null) {
                manager.reconcileOnDbThread(server);
            }
        });

        registerCommands();
    }

    private static void bootstrap(net.minecraft.server.MinecraftServer server) {
        registryAccess = server.registryAccess();
        AhConfig cfg = AhConfig.load();
        AhState.set(cfg);
        if (!cfg.enabled) {
            LOGGER.info("[AuctionHouse] module bị tắt trong config.");
            return;
        }
        DatabaseManager db = RankQuestAPI.database();
        repo = new AhRepository(db);
        repo.registerMigrations();
        blacklist = new AhBlacklist(cfg);
        manager = new AhManager(repo, blacklist);
        manager.scanStalePending();

        // Đăng ký module descriptor (hiển thị trong /rq admin info).
        try {
            if (RankQuestAPI.isServiceReady()) {
                RankQuestAPI.modules().register(ModuleDescriptor.builder(MOD_ID, "1.0.0")
                        .requires("rankquest-core")
                        .build());
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[AuctionHouse] khong dang ky duoc module descriptor: {}", e.toString());
        }
        LOGGER.info("[AuctionHouse] sẵn sàng (max {} listing, hết hạn sau {}h, thuế '{}').",
                cfg.max_listings_default, cfg.default_expiration_hours, cfg.transaction_tax_category);
    }

    // ================= Lệnh =================

    private static void registerCommands() {
        CommandRegistry.addPlayer(Commands.literal("ah")
                .executes(ctx -> open(ctx.getSource()))
                .then(Commands.literal("sell")
                        .then(Commands.argument("price", StringArgumentType.string())
                                .executes(ctx -> sell(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "price"), 1))
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                        .executes(ctx -> sell(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "price"),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))))
                .then(Commands.literal("search")
                        .then(Commands.argument("query", StringArgumentType.greedyString())
                                .executes(ctx -> search(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "query")))))
                .then(Commands.literal("listings")
                        .executes(ctx -> myListings(ctx.getSource())))
                .then(Commands.literal("expired")
                        .executes(ctx -> expired(ctx.getSource())))
                .then(Commands.literal("history")
                        .executes(ctx -> history(ctx.getSource())))
                .then(Commands.literal("collect")
                        .executes(ctx -> collect(ctx.getSource())))
                .then(Commands.literal("help")
                        .executes(ctx -> help(ctx.getSource()))));

        CommandRegistry.addRqGroup("ahadmin", group -> group
                .then(Commands.literal("reload")
                        .executes(ctx -> adminReload(ctx.getSource())))
                .then(Commands.literal("info")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(ctx -> adminInfo(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player")))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("listing_id", StringArgumentType.word())
                                .executes(ctx -> adminRemove(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "listing_id")))))
                .then(Commands.literal("blacklist")
                        .then(Commands.literal("add")
                                .then(Commands.argument("item_id", StringArgumentType.word())
                                        .executes(ctx -> adminBlacklist(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "item_id"), true))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("item_id", StringArgumentType.word())
                                        .executes(ctx -> adminBlacklist(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "item_id"), false))))));
    }

    private static ServerPlayer player(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer sp ? sp : null;
    }

    private static int open(CommandSourceStack source) {
        ServerPlayer p = player(source);
        if (p == null) {
            Message.line(source, "§cChỉ người chơi trong game dùng được /ah.");
            return 1;
        }
        if (!ready(p)) return 1;
        AhGui.open(p);
        return 1;
    }

    private static boolean ready(ServerPlayer p) {
        if (manager == null) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "§cAuction House chưa sẵn sàng (kiểm tra config/auctionhouse/config.json)."));
            return false;
        }
        return true;
    }

    private static int sell(CommandSourceStack source, String priceRaw, int amount) {
        ServerPlayer p = player(source);
        if (p == null) {
            Message.line(source, "§cChỉ người chơi trong game dùng được /ah sell.");
            return 1;
        }
        if (!ready(p)) return 1;
        manager.sellHeld(p, priceRaw, amount, msg -> p.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg)));
        return 1;
    }

    private static int search(CommandSourceStack source, String query) {
        ServerPlayer p = player(source);
        if (p == null) return 1;
        if (!ready(p)) return 1;
        AhGui.Session s = AhGui.session(p);
        s.query = query;
        s.view = AhGui.View.BROWSE;
        s.page = 0;
        AhGui.open(p, s);
        return 1;
    }

    private static int myListings(CommandSourceStack source) {
        ServerPlayer p = player(source);
        if (p == null || !ready(p)) return 1;
        AhGui.Session s = AhGui.session(p);
        s.view = AhGui.View.MY_LISTINGS;
        s.page = 0;
        AhGui.open(p, s);
        return 1;
    }

    private static int expired(CommandSourceStack source) {
        ServerPlayer p = player(source);
        if (p == null || !ready(p)) return 1;
        AhGui.Session s = AhGui.session(p);
        s.view = AhGui.View.COLLECT;
        s.page = 0;
        AhGui.open(p, s);
        return 1;
    }

    private static int history(CommandSourceStack source) {
        ServerPlayer p = player(source);
        if (p == null || !ready(p)) return 1;
        AhGui.Session s = AhGui.session(p);
        s.view = AhGui.View.HISTORY;
        s.page = 0;
        AhGui.open(p, s);
        return 1;
    }

    private static int collect(CommandSourceStack source) {
        ServerPlayer p = player(source);
        if (p == null || !ready(p)) return 1;
        AhGui.Session s = AhGui.session(p);
        s.view = AhGui.View.COLLECT;
        s.page = 0;
        AhGui.open(p, s);
        return 1;
    }

    private static int help(CommandSourceStack source) {
        Message.line(source, "§6===== Auction House =====");
        Message.line(source, "§e/ah §7- mở chợ");
        Message.line(source, "§e/ah sell <giá> [số lượng] §7- bán vật phẩm đang cầm (vd /ah sell 4.2k)");
        Message.line(source, "§e/ah search <từ khóa> §7- tìm theo tên / người bán");
        Message.line(source, "§e/ah listings §7- vật phẩm của tôi (chuột phải để huỷ)");
        Message.line(source, "§e/ah collect §7- nhận vật phẩm hết hạn / bị huỷ");
        Message.line(source, "§e/ah history §7- lịch sử mua bán");
        return 1;
    }

    // ================= Admin =================

    private static boolean isAdmin(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        return RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console);
    }

    private static int adminReload(CommandSourceStack source) {
        if (!isAdmin(source)) return Message.noPermission(source);
        AhConfig cfg = AhConfig.reload();
        AhState.set(cfg);
        if (blacklist != null) {
            blacklist = new AhBlacklist(cfg);
        }
        Message.line(source, "§aĐã nạp lại cấu hình Auction House (listing hiện có không bị ảnh hưởng).");
        return 1;
    }

    private static int adminInfo(CommandSourceStack source, String targetName) {
        if (!isAdmin(source)) return Message.noPermission(source);
        var server = RankQuestAPI.server();
        if (server == null) return 1;
        var target = server.getPlayerList().getPlayerByName(targetName);
        if (target == null) {
            Message.line(source, "§cChỉ tra được người chơi đang online: " + targetName);
            return 1;
        }
        var uuid = target.getUUID();
        int active = repo.countOpenBySellerSync(uuid);
        Message.line(source, "§6[AH] §f" + targetName + "§7: §f" + active + "§7 listing đang mở");
        var rows = manager != null ? manager.historySync(uuid, 10) : java.util.List.<AhRepository.TxRow>of();
        for (var tx : rows) {
            Message.line(source, "§7- " + tx.status() + " §f" + tx.itemLabel() + "§7 x" + tx.quantity()
                    + " §e" + tx.price().toPlainString() + "P");
        }
        return 1;
    }

    private static int adminRemove(CommandSourceStack source, String listingId) {
        if (!isAdmin(source)) return Message.noPermission(source);
        var op = manager != null ? manager.adminRemoveSync(listingId) : AhRepository.Op.fail(AhRepository.Kind.ERROR, "Chưa sẵn sàng");
        Message.line(source, op.kind() == AhRepository.Kind.OK
                ? "§a" + op.message() + " §7(vật phẩm đã trả về kho người bán)"
                : "§c" + op.message());
        return 1;
    }

    private static int adminBlacklist(CommandSourceStack source, String itemId, boolean add) {
        if (!isAdmin(source)) return Message.noPermission(source);
        // Blacklist runtime + hướng dẫn persist vào file.
        AhConfig cfg = AhState.config();
        if (add) {
            if (!cfg.blocked_item_ids.contains(itemId)) {
                cfg.blocked_item_ids.add(itemId);
            }
            Message.line(source, "§aĐã thêm §f" + itemId + " §avào blacklist (lưu ý: chỉnh file "
                    + "config/auctionhouse/blacklist.json để lưu vĩnh viễn).");
        } else {
            cfg.blocked_item_ids.remove(itemId);
            Message.line(source, "§aĐã xoá §f" + itemId + " §akhỏi blacklist runtime.");
        }
        return 1;
    }
}
