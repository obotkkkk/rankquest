package com.rankquest.veso;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.util.PointAmount;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Random;

/**
 * rankquest-veso: ve so cao hang ngay.
 *
 * <p>Moi ngay (00:00 gio Asia/Ho_Chi_Minh) he thong sinh day 7 vat pham muc tieu va luu vao
 * SQLite. Nguoi choi mua ve 20 Point (Point vao quy may chu), moi ve co san 7 o an; cao het
 * 7 o va doi chieu multiset voi muc tieu de nhan thuong toi 2.000.000 Point.</p>
 *
 * <p>{@code onInitialize()} chi dang ky lenh + listener. Manager (DB, economy, bank) duoc tao
 * lazy khi core da san sang.</p>
 */
public final class VesoModule implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Ly do ghi vao lich su Point / quy may chu. */
    public static final String REASON_BUY = "veso.buy";
    public static final String REASON_BUY_BANK = "veso.buy.bank";
    public static final String REASON_REFUND = "veso.buy.refund";
    public static final String REASON_WIN = "veso.win";
    public static final String REASON_PAYOUT = "veso.payout";
    public static final String REASON_PAYOUT_DEFICIT = "veso.payout.deficit";

    private static volatile VesoManager manager;
    private static volatile String announcedDay;

    public static synchronized VesoManager manager() {
        VesoManager current = manager;
        if (current == null) {
            current = new VesoManager(
                    RankQuestAPI.database(),
                    RankQuestAPI.economy(),
                    RankQuestAPI.serverBank(),
                    VesoConfig.get(),
                    new Random());
            manager = current;
        }
        return current;
    }

    @Override
    public void onInitialize() {
        VesoCommands.register();
        VesoEvents.register();

            com.rankquest.config.ConfigResetRegistry.register("veso", "Vé số",
                    "/rankquest/veso.json",
                    () -> net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir()
                            .resolve("rankquest/veso/veso.json"),
                    VesoConfig::reload);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (!RankQuestAPI.isReady()) {
                LOGGER.error("[RankQuest] veso: core chua san sang, module se thu lai khi co lenh");
                return;
            }
            VesoConfig config = VesoConfig.get();
            VesoManager m = manager();
            m.setConfig(config);
            m.todayAsync((day, created) -> {
                if (day == null) {
                    LOGGER.error("[RankQuest] veso: khong nap duoc muc tieu hom nay");
                    return;
                }
                announcedDay = day.day();
                LOGGER.info("[RankQuest] module veso da nap (ngay {}, {} vat pham muc tieu)",
                        day.day(), day.targets().length);
            });
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!RankQuestAPI.isReady()) {
                return;
            }
            int tick = server.getTickCount();
            // Moi giay: kiem tra moc 00:00 de sinh muc tieu ngay moi.
            if (tick % 20 == 0) {
                checkNewDay(server);
            }
            // Moi 60 giay: don ve het han con sot trong tui nguoi choi.
            if (tick % 1200 == 0) {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    VesoEvents.purge(player);
                }
            }
        });
    }

    /** Ngay doi (00:00) -> tao muc tieu moi va bao toan server. */
    private static void checkNewDay(MinecraftServer server) {
        VesoManager m = manager();
        String today = m.todayKey();
        if (today.equals(announcedDay)) {
            return;
        }
        m.todayAsync((day, created) -> {
            if (day == null) {
                return;
            }
            boolean fresh = announcedDay != null && !announcedDay.equals(day.day());
            announcedDay = day.day();
            if (!fresh) {
                return;
            }
            String text = VesoConfig.get().messages.new_day.replace("{day}", day.day());
            broadcast(server, VesoConfig.get().messages.prefix + text);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                VesoEvents.purge(player);
            }
            LOGGER.info("[RankQuest] veso: muc tieu moi cho ngay {}", day.day());
        });
    }

    public static void broadcast(MinecraftServer server, String text) {
        if (server == null || text == null) {
            return;
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
    }

    /**
     * Quy may chu khong du tra thuong: van tra du Point cho nguoi choi (da lam trong manager),
     * ghi WARN log chi tiet va bao ngay cho admin dang online.
     */
    public static void warnAdmins(VesoManager.Deficit deficit) {
        if (deficit == null) {
            return;
        }
        LOGGER.warn("[RankQuest] VESO WARN: quy may chu thieu {} Point khi tra thuong "
                        + "(player={}, ticket={}, payout={}, bank_before={})",
                PointAmount.format(deficit.deficit()), deficit.playerName(), deficit.ticketId(),
                deficit.payout(), PointAmount.format(deficit.bankBefore()));
        MinecraftServer server = RankQuestAPI.server();
        if (server == null) {
            return;
        }
        String text = VesoConfig.get().messages.prefix
                + "§c§l⚠ QUỸ MÁY CHỦ THIẾU §r§c- đã trả đủ §e" + deficit.payout()
                + " Point§c cho §f" + deficit.playerName()
                + "§c (vé §7" + deficit.ticketId() + "§c), thiếu §e"
                + PointAmount.format(deficit.deficit()) + " Point§c.";
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            try {
                if (RankQuestAPI.permissions().isAdmin(player.getScoreboardName())) {
                    player.sendSystemMessage(Component.literal(text));
                }
            } catch (RuntimeException ignored) {
                // khong de loi quyen lam hong thong bao
            }
        }
    }
}
