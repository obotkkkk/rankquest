package com.rankquest.rank;

import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Luong tao rank bang ve: chuot phai vao ve -> chat hien yeu cau nhap ten ->
 * nguoi choi go ten trong chat (hoac go "huy" de thoat, ve van con).
 */
public final class CustomRankFlow {

    /** 90 giay de go ten. */
    private static final long EXPIRE_MS = 90_000L;

    private record Pending(String ticketId, long expireAt) {
    }

    private static final Map<String, Pending> PENDING = new ConcurrentHashMap<>();

    private CustomRankFlow() {
    }

    public static void register() {
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            ItemStack stack = sp.getItemInHand(hand);
            String ticketId = TicketItems.ticketId(stack);
            if (ticketId == null) {
                return InteractionResult.PASS;
            }
            TicketStore store = RankQuestRank.manager().ticketStore();
            TicketDef def = store == null ? null : store.byId(ticketId);
            if (def == null) {
                say(sp, "§cVé này không còn hiệu lực.");
                return InteractionResult.SUCCESS;
            }
            begin(sp, def);
            return InteractionResult.SUCCESS;
        });

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            try {
                return allowChat(message, sender);
            } catch (RuntimeException e) {
                RankQuestRank.LOGGER.warn("[RankQuest] loi khi nhap ten rank: {}", e.toString());
                PENDING.remove(key(sender));
                return true;
            }
        });
    }

    private static boolean allowChat(net.minecraft.network.chat.PlayerChatMessage message,
                                     ServerPlayer sender) {
        {
            Pending pending = PENDING.get(key(sender));
            if (pending == null) {
                RankQuestRank.LOGGER.info("[CHATDBG rank-flow] {} -> khong pending, passthrough",
                        sender.getName().getString());
                return true;
            }
            RankQuestRank.LOGGER.info("[CHATDBG rank-flow] {} -> PENDING nhap ten rank (ticket {}), NUOT chat",
                    sender.getName().getString(), pending.ticketId());
            if (System.currentTimeMillis() > pending.expireAt()) {
                PENDING.remove(key(sender));
                say(sender, "§cĐã hết thời gian nhập tên rank. Chuột phải lại vào vé để làm tiếp.");
                return true;
            }
            String text = message.signedContent() == null ? "" : message.signedContent().trim();
            if (text.isEmpty()) {
                return false;
            }
            String lower = text.toLowerCase(java.util.Locale.ROOT);
            if (lower.equals("huy") || lower.equals("huỷ") || lower.equals("cancel") || lower.equals("thoat")) {
                PENDING.remove(key(sender));
                say(sender, "§eĐã huỷ tạo rank. Vé vẫn còn trong túi, chuột phải lại khi muốn.");
                return false;
            }
            PENDING.remove(key(sender));
            String ticketId = pending.ticketId();
            // Tao rank tren thread DB, khong block server thread
            RankQuestRank.manager().createCustomRankFromTicketAsync(
                    sender.getName().getString(), ticketId, text, result -> {
                say(sender, result);
                sender.displayClientMessage(Component.literal(result), true);
                if (result.startsWith("§a")) {
                    // da tru 1 ve trong DB -> bot 1 ve khoi tay
                    for (InteractionHand hand : InteractionHand.values()) {
                        ItemStack inHand = sender.getItemInHand(hand);
                        String id = TicketItems.ticketId(inHand);
                        if (ticketId.equals(id)) {
                            inHand.shrink(1);
                            break;
                        }
                    }
                }
            });
            return false; // khong dua cau vua go ra chat chung
        }
    }

    /** Xoa trang thai cho go ten cua 1 nguoi (khi thoat / doi rank). */
    public static void forget(ServerPlayer player) {
        if (player != null) {
            PENDING.remove(key(player));
        }
    }

    /** TU-CỨU /rq clearchat: xoá pending của 1 người; true nếu trước đó đang kẹt. */
    public static boolean clearPendingOf(java.util.UUID playerId) {
        if (playerId == null) {
            return false;
        }
        return PENDING.remove(playerId.toString()) != null;
    }

    /** Don cac muc da het han (goi dinh ky, tranh giu RAM). */
    public static void purgeExpired() {
        if (PENDING.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        PENDING.entrySet().removeIf(e -> now > e.getValue().expireAt());
    }

    /** Dang cho nguoi choi go ten rank (de khong chen tien to vao dong nhap). */
    public static boolean hasPending(ServerPlayer player) {
        Pending pending = PENDING.get(key(player));
        if (pending == null) {
            return false;
        }
        if (System.currentTimeMillis() > pending.expireAt()) {
            PENDING.remove(key(player));
            return false;
        }
        return true;
    }

    private static void begin(ServerPlayer player, TicketDef def) {
        PENDING.put(key(player), new Pending(def.id(), System.currentTimeMillis() + EXPIRE_MS));
        String color = "§" + def.color();
        say(player, "");
        say(player, "§8§m                                                 ");
        say(player, " " + color + "§l✉ " + def.name() + " §8[" + def.shortName() + "]");
        say(player, " §7Hãy §egõ tên rank§7 bạn muốn vào chat (2–" + def.maxNameLen() + " ký tự).");
        say(player, " §7Quyền lợi vé này: §e+" + def.questSlots() + " slot nhiệm vụ§7, §e+"
                + def.cancelPerDay() + " lượt huỷ§7, §e+" + def.rewardBonusPct() + "% §7thưởng Point.");
        say(player, " §7Gõ "
                + "§chuy§7 để huỷ (vé còn nguyên), hoặc chờ " + (EXPIRE_MS / 1000) + "s.");
        say(player, "§8§m                                                 ");
        say(player, "");
    }

    private static String key(ServerPlayer player) {
        return player.getUUID().toString();
    }

    private static void say(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal(message));
    }
}
