package com.rankquest.giveaway;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * rankquest-giveaway: module giveaway riêng cho admin.
 *
 * <ul>
 *   <li>{@code /rq giveaway} — admin mở GUI dựng thưởng (đồ + Point + số người + thời gian).</li>
 *   <li>{@code /giveaway join} — người chơi tham gia (broadcast có nút bấm).</li>
 *   <li>{@code /giveaway} — xem trạng thái; {@code /giveaway help}.</li>
 * </ul>
 *
 * <p>An toàn: item deposit được cache (ESC không mất), server dừng giữa giveaway → phát
 * ngay, thưởng cho người offline giữ lại trao khi vào lại, Point qua EconomyCoreApi
 * (nguồn ví admin / treasury — không tạo Point từ hư không), item chia đều KHÔNG nhân bản.</p>
 */
public final class GiveawayModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static GiveawayManager manager;

    public static synchronized GiveawayManager manager() {
        if (manager == null) {
            manager = new GiveawayManager();
        }
        return manager;
    }

    @Override
    public void onInitialize() {
        GiveawayCommands.register();
        // TU-CỨU /rq clearchat: xoá pending nhập số giveaway của chính admin
        com.rankquest.command.ChatPendingRegistry.register("giveaway",
                uuid -> manager().clearPendingInputOf(uuid));

        // Nhập số qua chat (Point / số người / thời gian)
        // v1.13.7 FIX NGHIÊM TRỌNG (nguyên nhân KHÔNG CHAT ĐƯỢC toàn server từ 1.13.3):
        // handleChat trả false = "KHÔNG xử lý" nhưng wrapper cũ trả thẳng false làm quyền
        // ALLOW => HỦY chat của TẤT CẢ người chơi. Đúng nghĩa: chỉ CANCEL khi ĐANG nuốt.
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            try {
                boolean swallowed = manager().handleChat(sender, message.signedContent());
                if (swallowed) {
                    LOGGER.info("[Giveaway] nuot chat cua {} (dang nhap so giveaway - tu het 30s).",
                            sender.getName().getString());
                }
                return !swallowed; // false=cancel CHỈ khi đã nuốt; ngược lại CHO ĐI TIẾP
            } catch (RuntimeException e) {
                LOGGER.warn("[Giveaway] loi xu ly chat input: {}", e.toString());
                return true;
            }
        });

        // Tick phát thưởng khi hết giờ (mỗi giây)
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0 && RankQuestAPI.isReady()) {
                manager().tick(server);
            }
        });

        // Trao thưởng chờ cho người vào lại + xoá pending nhập số khi thoát (tự chữa chat)
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                manager().deliverPendingOnJoin(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                manager().clearPendingInput(handler.player.getUUID()));

        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            GiveawayConfig cfg = GiveawayConfig.load();
            com.rankquest.config.ConfigResetRegistry.register("giveaway", "Giveaway (thời gian mặc định, nguồn Point)",
                    "/rankquest/giveaway.json", GiveawayConfig::configPath, GiveawayConfig::reload);
            try {
                RankQuestAPI.modules().register(ModuleDescriptor.builder("rankquest-giveaway", "1.0.0")
                        .requires("rankquest-core").build());
            } catch (RuntimeException ignored) {
                // đã đăng ký
            }
            LOGGER.info("[Giveaway] sẵn sàng (mặc định {}s, nguồn Point {}).",
                    cfg.defaultDurationSec, cfg.pointSource);
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            // Không mất thưởng: đang chạy thì phát ngay; đồ deposit trả lại admin
            GiveawayManager m = manager();
            GiveawayManager.Active a = m.active();
            if (a != null) {
                m.distribute(server, a);
            }
            m.returnDepositsOnStop(server);
        });
        LOGGER.info("[Giveaway] onInitialize xong.");
    }
}
