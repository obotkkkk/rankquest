package com.rankquest.economyshop;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.shop.RankQuestShop;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entrypoint của module rankquest-economyshop. */
public final class RankQuestEconomyShop implements ModInitializer {
    public static final String MOD_ID = "rankquest-economyshop";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        EconomyShopRegistrar.register(RankQuestShop.getRegistry(), LOGGER);

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            ShopPricing.init();
            PriceExport.write();
            PriceSync.init();
            try {
                EconomyShop.config();
            } catch (Throwable t) {
                LOGGER.error("[RankQuest] Không tải được cấu hình economyshop: {}", t.toString());
            }
        });

        CommandRegistry.addPlayer(Commands.literal("itemshop")
                .executes(ctx -> openItemShop(ctx.getSource())));

        CommandRegistry.addPlayer(Commands.literal("sellgui")
                .executes(ctx -> openSellGui(ctx.getSource())));

        CommandRegistry.addPlayer(Commands.literal("sell")
                .executes(ctx -> sellHeld(ctx.getSource())));

        // /sellhand: tên lệnh mới, dùng chung logic và nguồn giá economyshop/shop.json với /sell.
        CommandRegistry.addPlayer(Commands.literal("sellhand")
                .executes(ctx -> sellHeld(ctx.getSource())));

        // /sellall: bán mọi stack cùng loại với vật phẩm đang cầm trên tay chính.
        CommandRegistry.addPlayer(Commands.literal("sellall")
                .executes(ctx -> sellAll(ctx.getSource(), "hand"))
                .then(Commands.argument("target", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                new String[]{"hand"}, builder))
                        .executes(ctx -> sellAll(ctx.getSource(),
                                StringArgumentType.getString(ctx, "target")))));

        CommandRegistry.addRqGroup("economyshop", group -> group
                .then(Commands.literal("reload")
                        .executes(ctx -> reload(ctx.getSource()))));
    }

    private static int openItemShop(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /itemshop.");
            return 1;
        }
        ItemShopGui.open(player);
        return 1;
    }

    private static int openSellGui(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới mở được /sellgui.");
            return 1;
        }
        ItemSellGui.open(player);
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

    private static int sellAll(CommandSourceStack source, String target) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi trong game mới bán được.");
            return 1;
        }
        SellCommands.sellAll(player, target);
        return 1;
    }

    private static int reload(CommandSourceStack source) {
        boolean console = source.getEntity() == null;
        if (!RankQuestAPI.permissions().isAdminOrConsole(source.getTextName(), console)) {
            return Message.noPermission(source);
        }
        boolean ok = EconomyShop.reload();
        if (ok) {
            // Cập nhật bảng giá cho client: xuất lại file + gửi lại cho người đang online
            PriceExport.write();
            PriceSync.invalidate();
            var server = RankQuestAPI.server();
            if (server != null) {
                PriceSync.broadcast(server);
            }
            Message.line(source, "§aĐã tải lại cấu hình cửa hàng vật phẩm + gửi bảng giá mới cho client.");
        } else {
            Message.line(source, "§cCấu hình cửa hàng có lỗi — đã giữ bản hợp lệ gần nhất. Xem log để biết chi tiết.");
        }
        return 1;
    }
}
