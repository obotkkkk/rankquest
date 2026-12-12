package com.rankquest.rank;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/** rankquest-rank: rank server (160 rank), kho rank, rank tu tao bang ve, quyen loi theo rank. */
public final class RankQuestRank implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    private static RankManager manager;

    public static synchronized RankManager manager() {
        if (manager == null) {
            var configDir = FabricLoader.getInstance().getConfigDir().resolve("rankquest");
            RankStore store = new RankStore(configDir);
            store.reload();
            TicketStore ticketStore = new TicketStore(configDir);
            manager = new RankManager(RankQuestAPI.database(), RankQuestAPI.economy(), store, ticketStore);
        }
        return manager;
    }

    @Override
    public void onInitialize() {
        CommandRegistry.addPlayer(Commands.literal("rank")
                .executes(RankQuestRank::openGui)
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx.getSource(), 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(ctx -> list(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")))))
                .then(Commands.literal("buy")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(RankQuestRank::buy)))
                .then(Commands.literal("use")
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(RankQuestRank::use)))
                .then(Commands.literal("storage").executes(ctx -> storage(ctx.getSource())))
                .then(Commands.literal("create")
                        .then(Commands.argument("ten", StringArgumentType.greedyString())
                                .executes(RankQuestRank::create))));

        CommandRegistry.addPlayer(Commands.literal("ticket").executes(ctx -> tickets(ctx.getSource())));

        // /shopvip - cua hang VIP (tam thoi chi co muc rank tu tao)
        CommandRegistry.addPlayer(Commands.literal("shopvip")
                .executes(RankQuestRank::shopVip)
                .then(Commands.literal("list").executes(ctx -> shopVipList(ctx.getSource()))));

        // /khorank - kho rank (viet tat cua /rank storage)
        CommandRegistry.addPlayer(Commands.literal("khorank")
                .executes(ctx -> storage(ctx.getSource()))
                .then(Commands.argument("trang", IntegerArgumentType.integer(1))
                        .executes(ctx -> storagePage(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "trang")))));

        CommandRegistry.addRqGroup("rank", group -> group
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource(), 1)))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
                .then(Commands.literal("give")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(RankQuestRank::adminGive))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(RankQuestRank::adminRemove))))
                .then(Commands.literal("storage")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .executes(RankQuestRank::adminStorage)))
                .then(Commands.literal("ticket")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                        .executes(RankQuestRank::adminTicket)))));

        AbilityTicker.register();
        CustomRankFlow.register();
        ChatPrefix.register();
        Nametag.register();

        // don cache ca nhan khi thoat -> RAM khong tang theo so nick da tung vao
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register(
                (handler, server) -> {
                    try {
                        manager().forget(handler.getPlayer().getScoreboardName());
                        CustomRankFlow.forget(handler.getPlayer());
                    } catch (RuntimeException ignored) {
                        // khong de loi don cache lam hong su kien thoat
                    }
                });

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            manager();
            RankQuestAPI.setPerkProvider(name -> manager().perksFor(name));
            RankQuestAPI.setAbilityProvider(name -> manager().abilitiesFor(name));
            RankQuestAPI.setTopRankHook(new RankQuestAPI.TopRankHook() {
                @Override
                public String grant(String playerName, String rankId, String display, String prefix,
                                    com.rankquest.api.Perks perks) {
                    return manager().grantTopRank(playerName, rankId, display, prefix, perks);
                }

                @Override
                public String revoke(String playerName, String rankId) {
                    return manager().revokeTopRank(playerName, rankId);
                }
            });
            RankQuestAPI.setRankLineProvider(name -> {
                if (manager().isBot(name)) {
                    return "§8[§7BOT§8]";
                }
                String id = manager().activeRankId(name);
                String prefix = manager().activePrefix(name);
                if (id == null || prefix == null) {
                    return null;
                }
                return prefix + " §8(" + id + ")";
            });
        });

        LOGGER.info("[RankQuest] module rank da nap");
    }

    // ---------------- player commands ----------------

    private static int adminStorage(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        if (!(source.getEntity() instanceof ServerPlayer viewer)) {
            Message.line(source, "§6Kho rank của §f" + target + "§6:");
            for (RankManager.OwnedRank r : manager().owned(target)) {
                Message.line(source, "§8• §f" + r.rankId() + " §7- " + r.prefix()
                        + " §8(" + r.source() + ")");
            }
            if (manager().owned(target).isEmpty()) {
                Message.line(source, "§7Người này chưa có rank nào.");
            }
            return 1;
        }
        RankGui.openStorageOf(viewer, target);
        return 1;
    }

    private static int shopVip(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /shopvip. Dùng /shopvip list.");
            return 1;
        }
        if (manager().isBot(player.getName().getString())) {
            Message.line(source, "§cBot không dùng shop VIP.");
            return 1;
        }
        ShopVipGui.open(player, 1);
        return 1;
    }

    private static int shopVipList(CommandSourceStack source) {
        Message.line(source, "§6§lSHOP VIP §7- vé tạo rank riêng");
        if (manager().ticketStore() == null || manager().ticketStore().size() == 0) {
            Message.line(source, "§cChưa có vé nào trong config.");
            return 1;
        }
        for (TicketDef def : manager().ticketStore().enabled()) {
            Message.line(source, "§8• §" + def.color() + def.name() + " §8[" + def.shortName() + "] §7- §e"
                    + def.price() + " Point §8(+ " + def.questSlots() + " slot, +" + def.cancelPerDay()
                    + " huỷ, +" + def.rewardBonusPct() + "%)");
        }
        Message.line(source, "§7Mua trong §e/shopvip§7, dùng vé: chuột phải vào vé rồi gõ tên rank.");
        return 1;
    }

    private static int openGui(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được GUI rank. Dùng /rank list.");
            return 1;
        }
        if (manager().isBot(player.getName().getString())) {
            Message.line(source, "§cBot không có hệ thống rank (rank của bot là §7[BOT]§c).");
            return 1;
        }
        RankGui.open(player, 1);
        return 1;
    }

    private static int list(CommandSourceStack source, int page) {
        List<RankDef> all = manager().store().all();
        int perPage = 10;
        int pages = Math.max(1, (all.size() + perPage - 1) / perPage);
        int p = Math.min(Math.max(1, page), pages);
        Message.line(source, "§6§lRANK §7- trang " + p + "/" + pages + " §8(tổng " + all.size() + " rank)");
        int from = (p - 1) * perPage;
        for (int i = from; i < Math.min(all.size(), from + perPage); i++) {
            RankDef r = all.get(i);
            Message.line(source, "§8" + (i + 1) + ". §f" + r.id() + " §7- " + r.prefix()
                    + " §8| §e" + r.price() + " Point");
        }
        Message.line(source, "§7Mua: §e/rank buy <id>§7 · Dùng: §e/rank use <id>§7 · Kho: §e/rank storage");
        Message.line(source, "§7Trang tiếp: §e/rank list " + Math.min(p + 1, pages));
        return 1;
    }

    private static int buy(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (source.getEntity() == null) {
            Message.line(source, "§cChỉ người chơi trong game mới mua rank được.");
            return 1;
        }
        String id = StringArgumentType.getString(ctx, "id");
        manager().purchase(source.getTextName(), id, msg -> {
            Message.line(source, msg);
            if (source.getEntity() instanceof ServerPlayer sp) {
                sp.displayClientMessage(net.minecraft.network.chat.Component.literal(msg), true);
            }
        });
        return 1;
    }

    private static int use(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (source.getEntity() == null) {
            Message.line(source, "§cChỉ người chơi trong game mới dùng được.");
            return 1;
        }
        manager().setActive(source.getTextName(), StringArgumentType.getString(ctx, "id"),
                msg -> Message.line(source, msg));
        return 1;
    }

    private static int storagePage(CommandSourceStack source, int page) {
        if (source.getEntity() instanceof ServerPlayer player) {
            RankGui.openStorage(player, page);
            return 1;
        }
        return storage(source);
    }

    private static int storage(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            RankGui.openStorage(player);
            return 1;
        }
        String name = source.getTextName();
        List<RankManager.OwnedRank> owned = manager().owned(name);
        String active = manager().activeRankId(name);
        Message.line(source, "§6§lKHO RANK §7(" + owned.size() + " rank)");
        if (owned.isEmpty()) {
            Message.line(source, "§7Chưa có rank nào. Xem §e/rank§7 để mua.");
        }
        for (RankManager.OwnedRank r : owned) {
            boolean isActive = r.rankId().equals(active);
            Message.line(source, (isActive ? "§a▶ " : "§8• ") + r.prefix()
                    + " §8| §7nguồn: §f" + r.source() + (isActive ? " §a(đang dùng)" : ""));
        }
        return 1;
    }

    private static int create(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (source.getEntity() == null) {
            Message.line(source, "§cChỉ người chơi trong game mới tạo được rank.");
            return 1;
        }
        String ten = StringArgumentType.getString(ctx, "ten");
        manager().createCustomRank(source.getTextName(), ten, msg -> Message.line(source, msg));
        return 1;
    }

    private static int tickets(CommandSourceStack source) {
        if (source.getEntity() == null) {
            Message.line(source, "§cChỉ người chơi trong game mới xem được vé.");
            return 1;
        }
        int n = manager().tickets(source.getTextName());
        Message.line(source, "§7Vé của bạn: §e" + n);
        Message.line(source, "§7Tạo rank tự chọn: §e/rank create <tên> §8(tốn 1 vé)");
        return 1;
    }

    // ---------------- admin ----------------

    private static int reload(CommandSourceStack source) {
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        manager().store().reload();
        manager().invalidateAll();
        if (manager().ticketStore() != null) {
            manager().ticketStore().reload();
        }
        int soVe = manager().ticketStore() == null ? 0 : manager().ticketStore().size();
        Message.line(source, "§aĐã tải lại " + manager().store().size() + " rank và "
                + soVe + " vé từ file.");
        RankQuestAPI.database().audit(source.getTextName(), "rank.reload", null,
                manager().store().size() + "/" + soVe, "OK");
        return 1;
    }

    private static int adminGive(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        String id = StringArgumentType.getString(ctx, "id");
        String result = manager().adminGiveSync(target, id);
        Message.line(source, result);
        RankQuestAPI.database().audit(source.getTextName(), "rank.give", target, id, "OK");
        return 1;
    }

    private static int adminRemove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        String id = StringArgumentType.getString(ctx, "id");
        String result = manager().adminRemoveSync(target, id);
        Message.line(source, result);
        RankQuestAPI.database().audit(source.getTextName(), "rank.remove", target, id, "OK");
        return 1;
    }

    private static int adminTicket(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return Message.noPermission(source);
        }
        String target = NameKey.of(StringArgumentType.getString(ctx, "player"));
        int amount = IntegerArgumentType.getInteger(ctx, "amount");
        String result = manager().addTicketsSync(target, amount);
        Message.line(source, result);
        RankQuestAPI.database().audit(source.getTextName(), "rank.ticket", target, String.valueOf(amount), "OK");
        return 1;
    }

    private static boolean isAdmin(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        if (RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return true;
        }
        RankQuestAPI.database().audit(source.getTextName(), "denied", null, null, "DENIED");
        return false;
    }
}
