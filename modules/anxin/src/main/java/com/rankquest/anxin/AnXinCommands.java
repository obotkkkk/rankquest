package com.rankquest.anxin;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.command.CommandRegistry;
import com.rankquest.util.Message;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lệnh ăn xin:
 * <ul>
 *   <li>{@code /anxin} - kêu xin Point tới người chơi trong bán kính config.</li>
 *   <li>{@code /anxin help} - hướng dẫn.</li>
 *   <li>{@code /rq anxin reload} - nạp lại config (admin).</li>
 * </ul>
 *
 * <p><b>Cơ chế được xác định trước khi triển khai (theo spec):</b> HIỆN TẠI chỉ là
 * thông báo - người cho dùng {@code /bothi <player> <point>} (module bothi) để quyên
 * góp. KHÔNG tự tạo Point, KHÔNG tự trừ tiền ai. Khi admin chốt cơ chế quyên góp
 * riêng (GUI, thả item...) thì bổ sung sau.</p>
 */
public final class AnXinCommands {

    private final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Map<String, Integer>> dailyUse = new ConcurrentHashMap<>();
    /** v2 (chốt 1C): người đang "ăn xin" -> thời điểm hết hiệu lực (người khác cho nhanh). */
    private static final ConcurrentHashMap<UUID, Long> ACTIVE_BEG = new ConcurrentHashMap<>();

    /** Người này có phiên ăn xin còn hiệu lực không (dùng cho cú click cho nhanh). */
    public static boolean hasActiveBeg(UUID playerId) {
        Long expire = ACTIVE_BEG.get(playerId);
        if (expire == null) {
            return false;
        }
        if (System.currentTimeMillis() > expire) {
            ACTIVE_BEG.remove(playerId, expire);
            return false;
        }
        return true;
 }

 /** Mở GUI cho nhanh (gọi từ UseEntityCallback khi người cho cúi + click người xin). */
 public static void openGiveGui(ServerPlayer giver, ServerPlayer beggar) {
 AnXinGiveGui.open(giver, beggar);
 }

    public AnXinCommands() {
    }

    public void register() {
        CommandRegistry.addPlayer(Commands.literal("anxin")
                .executes(ctx -> beg(ctx.getSource()))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource()))));

        CommandRegistry.addRqGroup("anxin", group -> group
                .then(Commands.literal("reload").executes(ctx -> {
                    if (!admin(ctx.getSource())) {
                        return Message.noPermission(ctx.getSource());
                    }
                    AnXinConfig.reload();
                    Message.line(ctx.getSource(), "§aĐã nạp lại anxin.json");
                    return 1;
                })));
    }

    private int help(CommandSourceStack source) {
        AnXinConfig cfg = AnXinConfig.get();
        Message.line(source, "§e§l✦ ĂN XIN ✦");
        Message.line(source, "§e/anxin §7- kêu xin Point tới người chơi gần đây (bán kính §f"
                + trim(cfg.notifyRadius) + "§7 block)");
        Message.line(source, "§7Cooldown: §e" + cfg.cooldownSeconds + "s"
                + " §7| Giới hạn: §e" + cfg.dailyLimit + " §7lần/ngày");
        Message.line(source, "§7Người MUỐN CHO dùng: §f/bothi <tên> <point> §7- chuyển thẳng Point.");
        Message.line(source, "§7Hiện tại §oăn xin chỉ là thông báo§o§7 - không tự trừ tiền ai.");
        Message.line(source, "§7Lỗi thường gặp: đang cooldown, hết lượt hôm nay, không ai lân cận.");
        return 1;
    }

    private int beg(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            Message.line(source, "§cChỉ người chơi dùng được /anxin.");
            return 1;
        }
        AnXinConfig cfg = AnXinConfig.get();
        if (!cfg.enabled) {
            Message.line(source, cfg.messages.disabled);
            return 1;
        }
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(player.getUUID());
        if (last != null && cfg.cooldownSeconds > 0
                && now - last < cfg.cooldownSeconds * 1000L) {
            long wait = cfg.cooldownSeconds * 1000L - (now - last);
            Message.line(source, cfg.messages.cooldown
                    .replace("{seconds}", Long.toString((wait + 999) / 1000)));
            return 1;
        }
        if (cfg.dailyLimit > 0 && usedToday(player.getUUID()) >= cfg.dailyLimit) {
            Message.line(source, cfg.messages.dailyLimit
                    .replace("{limit}", Integer.toString(cfg.dailyLimit)));
            return 1;
        }
        cooldowns.put(player.getUUID(), now);
        bumpDaily(player.getUUID());
        // v2 (chốt 1C): đánh dấu phiên ăn xin còn hiệu lực begActiveSeconds
        ACTIVE_BEG.put(player.getUUID(),
                System.currentTimeMillis() + AnXinConfig.get().begActiveSeconds * 1000L);

        String name = player.getName().getString();
        String line = cfg.messages.beg.replace("{player}", name);
        MinecraftServer server = RankQuestAPI.server();
        int notified = 0;
        if (server != null) {
            if (cfg.notifyRadius <= 0) {
                // Toàn server
                server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
                notified = server.getPlayerList().getPlayers().size();
            } else {
                double r2 = cfg.notifyRadius * cfg.notifyRadius;
                for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                    if (other.getUUID().equals(player.getUUID())
                            || other.level() != player.level()
                            || other.distanceToSqr(player) > r2) {
                        continue;
                    }
                    other.sendSystemMessage(Component.literal(line));
                    if (cfg.soundEnabled) {
                        other.level().playSound(null, other.getX(), other.getY(), other.getZ(),
                                SoundEvents.VILLAGER_HURT, SoundSource.MASTER, 0.4f, 1.4f);
                    }
                    notified++;
                }
            }
        }
        // Ghi log giao dịch nếu sau này có chuyển tiền - hiện tại chỉ log sự kiện xin
        Message.line(source, cfg.messages.sent
                .replace("{radius}", trim(cfg.notifyRadius))
                + (notified == 0 ? " §8(chẳng có ai lân cận...)" : " §8(" + notified + " người nhận tin)"));
        return 1;
    }

    // ================= Giới hạn ngày (giống antrom) =================

    private int usedToday(UUID playerId) {
        Map<String, Integer> days = dailyUse.get(playerId);
        if (days == null) {
            return 0;
        }
        Integer count = days.get(LocalDate.now().toString());
        return count == null ? 0 : count;
    }

    private void bumpDaily(UUID playerId) {
        String today = LocalDate.now().toString();
        dailyUse.compute(playerId, (k, days) -> {
            if (days == null || !days.containsKey(today)) {
                Map<String, Integer> fresh = new ConcurrentHashMap<>();
                fresh.put(today, 1);
                return fresh;
            }
            days.compute(today, (d, c) -> (c == null ? 0 : c) + 1);
            return days;
        });
    }

    private static boolean admin(CommandSourceStack source) {
        return RankQuestAPI.permissions().isAdminOrConsole(
                source.getTextName(), source.getEntity() == null);
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : Double.toString(v);
    }
}
