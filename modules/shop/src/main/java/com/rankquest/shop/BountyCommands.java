package com.rankquest.shop;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;

public final class BountyCommands {
    private BountyCommands() {}

    public static void register() {
        CommandRegistry.addPlayer(Commands.literal("bounty")
                .executes(ctx -> open(ctx.getSource()))
                .then(Commands.literal("list").executes(ctx -> open(ctx.getSource())))
                .then(Commands.literal("accept")
                        .then(Commands.argument("bountyId", StringArgumentType.word())
                                .executes(ctx -> accept(ctx.getSource(), StringArgumentType.getString(ctx, "bountyId")))))
                .then(Commands.literal("cancel")
                        .then(Commands.argument("bountyId", StringArgumentType.word())
                                .executes(ctx -> cancel(ctx.getSource(), StringArgumentType.getString(ctx, "bountyId")))))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests(com.rankquest.util.Suggest.players())
                        .then(Commands.argument("point", StringArgumentType.word())
                                .executes(ctx -> create(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "point"))))));
        CommandRegistry.addPlayer(Commands.literal("ah")
                .then(Commands.literal("kill")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests(com.rankquest.util.Suggest.players())
                                .then(Commands.argument("point", StringArgumentType.word())
                                        .executes(ctx -> createViaAh(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "point")))))));
    }

    private static int open(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§cChỉ người chơi mới dùng được GUI Kill Bounty."));
            return 1;
        }
        BountyGui.open(player);
        return 1;
    }

    private static int create(CommandSourceStack source, String target, String pointRaw) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("§cChỉ người chơi mới treo Kill Bounty."));
            return 1;
        }

        final BigDecimal reward;
        try { reward = PointAmount.parse(pointRaw); }
        catch (IllegalArgumentException e) {
            player.sendSystemMessage(Component.literal("§c" + e.getMessage()));
            return 1;
        }
        if (reward.signum() <= 0) {
            player.sendSystemMessage(Component.literal("§cPoint thưởng phải lớn hơn 0"));
            return 1;
        }
        RankQuestAPI.database().async("bounty.create", () -> {
            BountyRepository.Operation op = ShopModule.bountyRepository()
                    .create(player.getName().getString(), NameKey.of(target), reward, System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> player.sendSystemMessage(Component.literal(op.message())));
        });
        return 1;
    }

    private static int createViaAh(CommandSourceStack source, String target, String pointRaw) {
        return create(source, target, pointRaw);
    }

    private static int accept(CommandSourceStack source, String bountyId) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 1;
        RankQuestAPI.database().async("bounty.accept", () -> {
            BountyRepository.Operation op = ShopModule.bountyRepository()
                    .accept(bountyId, player.getName().getString(), System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> player.sendSystemMessage(Component.literal(op.message())));
        });
        return 1;
    }

    private static int cancel(CommandSourceStack source, String bountyId) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 1;
        RankQuestAPI.database().async("bounty.cancel", () -> {
            BountyRepository.Operation op = ShopModule.bountyRepository()
                    .cancel(bountyId, player.getName().getString(), System.currentTimeMillis());
            RankQuestAPI.server().execute(() -> player.sendSystemMessage(Component.literal(op.message())));
        });
        return 1;
    }
}
