package com.rankquest.gachapet;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Entrypoint module rankquest-gachapet. */
public final class GachaPet implements ModInitializer {

    public static final String MOD_ID = "rankquest-gachapet";
    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    @Override
    public void onInitialize() {
        // 1. Tick: pet đi theo + giữ buff (mỗi 10 ticks Controller tự phân kỳ)
        ServerTickEvents.END_SERVER_TICK.register(GachaPet::tick);

        // 2. Chuột phải Pet Key / Thẻ Point
        UseItemCallback.EVENT.register(GachaPet::onUseItem);

        // 3. Đồng bộ khi join / quit / đổi dimension / respawn
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                GpPetEffect.sync(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            GpPetController.despawn(handler.player.getUUID());
            // Dọn trạng thái spin giữa chừng - tránh chặn lượt quay sau khi relog
            GpChestAnimation.clearPlaying(handler.player.getUUID());
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, from, to) ->
                GpPetEffect.sync(player));
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register(
                (oldPlayer, newPlayer, alive) -> GpPetEffect.sync(newPlayer));

        // 4. Server ready: nạp config, đăng ký pet types + TaxModifierProvider
        ServerLifecycleEvents.SERVER_STARTED.register(GachaPet::bootstrap);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> GpPetController.clearAll());

        // 5. Lệnh
        registerCommands();
        LOGGER.info("[GachaPet] onInitialize xong.");
    }

    private static void bootstrap(MinecraftServer server) {
        try {
            GpState.set(GpConfig.load());
            GpPetRegistry.registerToCore();
            if (RankQuestAPI.isServiceReady() && RankQuestAPI.taxManager() != null) {
                RankQuestAPI.taxManager().modifiers().registerProvider(new GpTaxModifierProvider());
                LOGGER.info("[GachaPet] đã đăng ký TaxModifierProvider '{}'.",
                        GpTaxModifierProvider.PROVIDER_ID);
            }
            try {
                RankQuestAPI.modules().register(ModuleDescriptor.builder(MOD_ID, "1.1.0")
                        .requires("rankquest-core")
                        .build());
            } catch (RuntimeException ignored) {
                // đã đăng ký (reload)
            }
            LOGGER.info("[GachaPet] sẵn sàng: {} pet, rương 1/2/3 = {}/{}/{} Point.",
                    GpPetRegistry.count(),
                    GpState.config().chest1Price,
                    GpState.config().chest2Price,
                    GpState.config().chest3Price);
        } catch (Throwable t) {
            LOGGER.error("[GachaPet] bootstrap lỗi: {}", t.toString(), t);
        }
    }

    private static void tick(MinecraftServer server) {
        GpPetController.tick(server);
    }

    /** Chuột phải: Pet Key -> GUI quay; Thẻ Point -> cộng Point (trừ thuế TNCN). */
    private static InteractionResult onUseItem(net.minecraft.world.entity.player.Player entity,
                                               net.minecraft.world.level.Level level,
                                               InteractionHand hand) {
        if (!(entity instanceof ServerPlayer player) || level.isClientSide()) {
            return InteractionResult.PASS;
        }
        ItemStack stack = player.getItemInHand(hand);
        if (GpItems.isPetKey(stack)) {
            GpPetRarity rarity = GpItems.keyRarity(stack);
            if (rarity == null) {
                rarity = GpPetRarity.COMMON;
            }
            player.closeContainer();
            KeyOpenGui.open(player, rarity);
            return InteractionResult.SUCCESS;
        }
        if (GpItems.isPointCard(stack)) {
            long points = GpItems.cardPoints(stack);
            if (points > 0) {
                long tax = GachaEngine.pointCardTax(GpState.config(), points);
                long net = points - tax;
                var wallet = com.rankquest.api.economy.AccountRef.playerWallet(
                        player.getName().getString());
                var request = com.rankquest.api.economy.TransactionRequest.builder()
                        .from(com.rankquest.api.economy.AccountRef.serverTreasury())
                        .to(wallet)
                        .amount(java.math.BigDecimal.valueOf(net))
                        .type(com.rankquest.api.economy.TransactionType.REWARD)
                        .taxCategory("none")
                        .reason("gacha-point-card")
                        .idempotencyKey("gp-card:" + stack.hashCode() + ":" + System.nanoTime())
                        .actor(player.getName().getString())
                        .meta("module", "gachapet")
                        .meta("tax", Long.toString(tax))
                        .build();
                RankQuestAPI.transactions().executeAsync(request, result -> {
                    if (result.ok()) {
                        stack.shrink(1);
                        player.sendSystemMessage(Component.literal(
                                "§b💎 Nhận §a" + net + " Point §7(thuế TNCN §e" + tax + "§7)."));
                    } else {
                        player.sendSystemMessage(Component.literal("§c" + result.error()));
                    }
                });
            }
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    // ================= Lệnh =================

    private static void registerCommands() {
        CommandRegistry.addPlayer(Commands.literal("gacha")
                .executes(ctx -> {
                    ServerPlayer p = player(ctx.getSource());
                    if (p != null) {
                        GachaChestGui.open(p);
                    }
                    return 1;
                }));
        CommandRegistry.addPlayer(Commands.literal("pet")
                .executes(ctx -> {
                    ServerPlayer p = player(ctx.getSource());
                    if (p != null) {
                        PetInventoryGui.open(p);
                    }
                    return 1;
                }));
        CommandRegistry.addRqGroup("gachapet", group -> group
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            if (!admin(ctx.getSource())) {
                                return Message.noPermission(ctx.getSource());
                            }
                            GpState.set(GpConfig.reload());
                            Message.line(ctx.getSource(), "§aĐã nạp lại gachapet.json.");
                            return 1;
                        }))
                .then(Commands.literal("givekey")
                        .then(Commands.argument("rarity", StringArgumentType.word())
                                .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        new String[]{"COMMON", "UNCOMMON", "RARE"}, builder))
                                .executes(ctx -> {
                                    if (!admin(ctx.getSource())) {
                                        return Message.noPermission(ctx.getSource());
                                    }
                                    ServerPlayer p = player(ctx.getSource());
                                    if (p == null) {
                                        Message.line(ctx.getSource(), "§cChỉ người chơi dùng được.");
                                        return 1;
                                    }
                                    GpPetRarity rarity = GpPetRarity.parse(
                                            StringArgumentType.getString(ctx, "rarity"));
                                    giveKey(p, rarity);
                                    Message.line(ctx.getSource(), "§aĐã đưa Key Pet " + rarity.displayName());
                                    return 1;
                                }))));
    }

    private static void giveKey(ServerPlayer player, GpPetRarity rarity) {
        ItemStack key = GpItems.petKey(rarity);
        if (!player.getInventory().add(key)) {
            player.drop(key, false);
        }
        player.sendSystemMessage(Component.literal("§e🔑 Nhận §f" + GachaEngine.keyLabel(rarity)));
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static ServerPlayer player(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer sp ? sp : null;
    }
}
