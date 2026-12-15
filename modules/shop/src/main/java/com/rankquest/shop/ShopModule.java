package com.rankquest.shop;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.command.CommandRegistry;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.rank.RankQuestRank;
import com.rankquest.util.Message;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.api.ModInitializer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;

public final class ShopModule implements ModInitializer {
    private static final ShopRegistry REGISTRY = new ShopRegistry();
    private static final VipRankShop VIP = new VipRankShop();
    private static AuctionRepository AUCTION;
    private static AuctionClock AUCTION_CLOCK;
    private static AuctionEngine AUCTION_ENGINE;
    private static BountyRepository BOUNTY;
    private static BountyEngine BOUNTY_ENGINE;
    private static BountyClock BOUNTY_CLOCK;
    private static long lastBountyUptime=-1L;
    private static long lastPersistedUptime=-1L;
    private static SellConfig SELL_CONFIG;

    public static ShopRegistry registry() {
        return REGISTRY;
    }
    public static AuctionRepository auctionRepository() { return AUCTION; }
    public static BountyRepository bountyRepository() { return BOUNTY; }
    public static SellConfig sellConfig() { return SELL_CONFIG; }

    @Override
    public void onInitialize() {
        java.nio.file.Path configDir = RankQuestAPI.config().file().getParent();
        SELL_CONFIG = new SellConfig(configDir);
        REGISTRY.register(new RankShopCategory());
        REGISTRY.register(VIP);
        REGISTRY.register(new AuctionShopCategory());
        REGISTRY.register(new BountyShopCategory());
        REGISTRY.register(new ComingSoonShopCategory());
        AUCTION_CLOCK=new AuctionClock(0L);
        AUCTION_ENGINE=new AuctionEngine(AUCTION_CLOCK);
        AUCTION=new AuctionRepository(RankQuestAPI.database(),AUCTION_ENGINE);
        AUCTION.registerMigrations();
        RankQuestAPI.database().async("auction.clock.load", () -> {
            try {
                long persisted=AUCTION.uptimeSeconds();
                AUCTION_CLOCK.setPersistedSeconds(persisted);
            } catch(Exception ignored) {}
        });
        BOUNTY_CLOCK = new BountyClock(0L);
        BOUNTY_ENGINE = new BountyEngine(BOUNTY_CLOCK);
        BOUNTY = new BountyRepository(RankQuestAPI.database(), BOUNTY_ENGINE);
        BOUNTY.registerMigrations();
        RankQuestAPI.database().async("bounty.clock.load", () -> {
            try {
                long persisted = BOUNTY.uptimeSeconds();
                BOUNTY_CLOCK.setPersistedSeconds(persisted);
            } catch (Exception ignored) {}
        });
        REGISTRY.register(new NormalShopCategory());
        BountyCommands.register();
        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((world, killer, killed, damageSource) -> {
            if (killer instanceof ServerPlayer killerPlayer && killed instanceof ServerPlayer killedPlayer
                    && BOUNTY != null) {
                RankQuestAPI.database().async("bounty.player-kill", () ->
                        BOUNTY.completeByKill(killerPlayer.getName().getString(),
                                killedPlayer.getName().getString(), System.currentTimeMillis()));
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickAuctionClock();
            tickBountyClock();
        });

        CommandRegistry.addPlayer(Commands.literal("shop")
                .executes(ctx -> openShop(ctx.getSource())));

        CommandRegistry.addPlayer(Commands.literal("shopvip")
                .executes(ctx -> openVip(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> shopVipList(ctx.getSource()))));
        CommandRegistry.addPlayer(Commands.literal("sell")
                .executes(ctx -> sellHeld(ctx.getSource())));
        CommandRegistry.addPlayer(Commands.literal("sellgui")
                .executes(ctx -> openSellGui(ctx.getSource())));
        CommandRegistry.addPlayer(Commands.literal("ah")
                .executes(ctx -> openAuction(ctx.getSource()))
                .then(Commands.literal("sell")
                        .then(Commands.argument("point",StringArgumentType.word())
                                .then(Commands.argument("amount",IntegerArgumentType.integer(1))
                                        .executes(ctx -> sellAuction(ctx.getSource(),
                                                StringArgumentType.getString(ctx,"point"),
                                                IntegerArgumentType.getInteger(ctx,"amount"))))))
                .then(Commands.literal("claim").executes(ctx -> claimAuction(ctx.getSource())))
                .then(Commands.literal("cancel")
                        .then(Commands.argument("listingId",StringArgumentType.word())
                                .executes(ctx -> cancelAuction(ctx.getSource(),
                                        StringArgumentType.getString(ctx,"listingId"))))));
    }

    private static void tickAuctionClock() {
        if(AUCTION_CLOCK==null||AUCTION==null) return;
        long uptime=AUCTION_CLOCK.getAsLong();
        if(uptime==lastPersistedUptime) return;
        if(uptime-lastPersistedUptime<1) return;
        lastPersistedUptime=uptime;
        RankQuestAPI.database().async("auction.clock", () -> {
            try { AUCTION.persistUptime(uptime); AUCTION.expireDirect(uptime,System.currentTimeMillis()); }
            catch(Exception ignored) {}
        });
    }

    private static void tickBountyClock() {
        if (BOUNTY_CLOCK == null || BOUNTY == null) return;
        long uptime = BOUNTY_CLOCK.getAsLong();
        if (uptime == lastBountyUptime) return;
        if (uptime - lastBountyUptime < 1) return;
        lastBountyUptime = uptime;
        RankQuestAPI.database().async("bounty.clock", () -> {
            try {
                BOUNTY.persistUptime(uptime);
                BOUNTY.expireDirect(uptime, System.currentTimeMillis());
            } catch (Exception ignored) {}
        });
    }

    private static int createBountyViaAh(CommandSourceStack source, String target, String pointRaw) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            com.rankquest.util.Message.line(source, "§cChỉ người chơi trong game mới treo Kill Bounty.");
            return 1;
        }
        final java.math.BigDecimal reward;
        try { reward = com.rankquest.util.PointAmount.parse(pointRaw); }
        catch (IllegalArgumentException e) {
            com.rankquest.util.Message.line(source, "§c" + e.getMessage());
            return 1;
        }
        RankQuestAPI.database().async("bounty.create-ah", () -> {
            BountyRepository.Operation op = BOUNTY.create(player.getName().getString(),
                    target, reward, System.currentTimeMillis());
            RankQuestAPI.server().execute(() ->
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(op.message())));
        });
        return 1;
    }

    private static int openAuction(CommandSourceStack source) {
        if(!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source,"§cChỉ người chơi trong game mới mở được /ah.");
            return 1;
        }
        AuctionGui.open(player);
        return 1;
    }

    private static int sellAuction(CommandSourceStack source,String point,int amount) {
        if(!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source,"§cChỉ người chơi trong game mới bán được.");
            return 1;
        }
        AuctionCommands.sell(player,point,amount);
        return 1;
    }

    private static int claimAuction(CommandSourceStack source) {
        if(!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source,"§cChỉ người chơi trong game mới nhận được.");
            return 1;
        }
        AuctionCommands.claim(player);
        return 1;
    }

    private static int cancelAuction(CommandSourceStack source,String listingId) {
        if(!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source,"§cChỉ người chơi trong game mới huỷ được.");
            return 1;
        }
        AuctionCommands.cancel(player,listingId);
        return 1;
    }

    private static int openShop(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /shop.");
            return 1;
        }
        ShopHubGui.open(player);
        return 1;
    }

    private static int sellHeld(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới bán được.");
            return 1;
        }
        SellCommands.sellHeld(player);
        return 1;
    }

    private static int openSellGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /sellgui.");
            return 1;
        }
        SellGui.open(player);
        return 1;
    }

    private static int openVip(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /shopvip.");
            return 1;
        }
        VipRankShop.open(player, 1);
        return 1;
    }

    private static int shopVipList(CommandSourceStack source) {
        if (!VIP.available()) {
            Message.line(source, "§cShop VIP hiện không khả dụng vì module rank đã tắt.");
            return 1;
        }
        Message.line(source, "§6§lSHOP VIP §7- vé tạo rank riêng");
        try {
            var api = com.rankquest.rank.RankShopApi.create();
            for (var def : api.tickets()) {
                Message.line(source, "§8• §" + def.color() + def.name() + " §8[" + def.shortName() + "] §7- §e"
                        + def.price() + " Point §8(+ " + def.questSlots() + " slot, +" + def.cancelPerDay()
                        + " huỷ, +" + def.rewardBonusPct() + "%)");
            }
        } catch (Throwable e) {
            Message.line(source, "§cKhông đọc được danh sách vé Shop VIP.");
        }
        Message.line(source, "§7Mua trong §e/shopvip§7, dùng vé: chuột phải vào vé rồi gõ tên rank.");
        return 1;
    }
}
