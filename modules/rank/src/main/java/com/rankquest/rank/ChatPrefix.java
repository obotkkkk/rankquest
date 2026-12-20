package com.rankquest.rank;

import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * Gan tien to rank vao chat: "<prefix><Ten> noi gi".
 *
 * Chi chay phia server nen nguoi choi khong can cai mod.
 */
public final class ChatPrefix {

    private ChatPrefix() {
    }

    public static void register() {
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            try {
                return allow(message, sender);
            } catch (RuntimeException e) {
                RankQuestRank.LOGGER.warn("[RankQuest] loi gan prefix chat, cho chat chay binh thuong: {}",
                        e.toString());
                return true; // loi thi de chat di tiep, khong chan nguoi choi
            }
        });
    }

    private static boolean allow(net.minecraft.network.chat.PlayerChatMessage message,
                                 net.minecraft.server.level.ServerPlayer sender) {
        {
            if (CustomRankFlow.hasPending(sender)) {
                RankQuestRank.LOGGER.info("[CHATDBG rank] {} -> pending nhap ten rank, passthrough",
                        sender.getName().getString());
                return true; // dang nhap ten rank cho ve -> de CustomRankFlow xu ly
            }
            RankManager manager = RankQuestRank.manager();
            String prefix = manager.displayPrefix(sender.getName().getString());
            if (prefix == null || prefix.isEmpty()) {
                RankQuestRank.LOGGER.info("[CHATDBG rank] {} -> khong co prefix, passthrough",
                        sender.getName().getString());
                return true;
            }
            RankQuestRank.LOGGER.info("[CHATDBG rank] {} -> co prefix, cancel + rebroadcast",
                    sender.getName().getString());
            MinecraftServer server = com.rankquest.api.RankQuestAPI.server();
            if (server == null) {
                return true;
            }
            // Prefix giữ nguyên 100% (kể cả khoảng trắng "[ dev ]", mã màu, ký tự đặc biệt);
            // khoảng trắng phân tách là component RIÊNG nên không bao giờ dính vào username.
            Component line = Component.literal(PrefixText.sanitize(prefix))
                    .append(Component.literal(" "))
                    .append(Component.literal("<" + sender.getName().getString() + "> "))
                    .append(message.decoratedContent());
            server.getPlayerList().broadcastSystemMessage(line, false);
            RankQuestRank.LOGGER.info("[chat] {}", line.getString());
            return false; // da tu phat lai voi tien to
        }
    }
}
