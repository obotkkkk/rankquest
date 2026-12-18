package com.rankquest.veso;

import com.rankquest.api.RankQuestAPI;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Su kien cua module ve so:
 * <ul>
 *   <li>Chuot phai vao ve trong tay -> mo GUI cao (hoac bao ve da het han va xoa ve).</li>
 *   <li>Nguoi choi vao server -> don ve het han con trong tui.</li>
 * </ul>
 */
public final class VesoEvents {

    private VesoEvents() {
    }

    public static void register() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = serverPlayer.getItemInHand(hand);
            String ticketId = VesoItemFactory.ticketId(stack);
            if (ticketId == null) {
                return InteractionResult.PASS;
            }
            if (!RankQuestAPI.isReady()) {
                serverPlayer.sendSystemMessage(Component.literal(
                        VesoConfig.get().messages.prefix + "§cHệ thống chưa sẵn sàng."));
                return InteractionResult.SUCCESS;
            }
            VesoGui.openScratch(serverPlayer, ticketId);
            return InteractionResult.SUCCESS;
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!RankQuestAPI.isReady() || !VesoConfig.get().purge_expired_on_join) {
                return;
            }
            ServerPlayer player = handler.getPlayer();
            server.execute(() -> VesoModule.manager().todayAsync((day, created) -> purge(player)));
        });
    }

    /** Xoa cac ve khac ngay hien tai khoi tui nguoi choi va bao 1 lan. */
    public static void purge(ServerPlayer player) {
        if (player == null || !RankQuestAPI.isReady()) {
            return;
        }
        VesoModule.manager().purgeExpiredAsync(player, removed -> {
            if (removed <= 0) {
                return;
            }
            VesoConfig.Messages msg = VesoConfig.get().messages;
            String text = removed == 1
                    ? msg.expired
                    : msg.expired_other.replace("{count}", String.valueOf(removed));
            player.sendSystemMessage(Component.literal(msg.prefix + text));
        });
    }
}
