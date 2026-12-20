package com.rankquest.antrom;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.util.NameKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Logic ăn trộm - tách khỏi command để test được.
 *
 * <p>Quy tắc (SPEC Ăn Trộm): chọn người gần nhất trong cùng dimension + khoảng cách
 * config; không trộm chính mình, không bot, không offline; cooldown + giới hạn ngày;
 * THÀNH CÔNG: giao dịch ATOMIC qua EconomyCoreApi (trừ mục tiêu, cộng kẻ trộm đúng số
 * đó - không tạo Point từ hư không, không vượt số dư); THẤT BẠI: không thay đổi Point.</p>
 */
public final class AnTromLogic {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    /** UUID -> (ngày -> số lần). */
    private final ConcurrentHashMap<UUID, Map<String, Integer>> dailyUse = new ConcurrentHashMap<>();
    /** Cooldown broadcast THẤT BẠI toàn server (chống spam chat). */
    private long lastFailBroadcastMs = 0;

    public record Check(boolean ok, String error, ServerPlayer target) {
        public static Check pass(ServerPlayer target) {
            return new Check(true, null, target);
        }

        public static Check fail(String error) {
            return new Check(false, error, null);
        }
    }

    /**
     * Chọn + kiểm tra mục tiêu: cùng dimension, khoảng cách, không phải mình,
     * không bot, dimension cấm, cooldown, giới hạn ngày.
     */
    public Check findTarget(ServerPlayer thief) {
        AnTromConfig cfg = AnTromConfig.get();
        if (!cfg.enabled) {
            return Check.fail("Ăn trộm đang bị tắt trên server này.");
        }
        MinecraftServer server = RankQuestAPI.server();
        if (server == null) {
            return Check.fail("Hệ thống chưa sẵn sàng.");
        }
        if (cfg.bannedWorlds.contains(thief.level().dimension().identifier().toString())) {
            return Check.fail(cfg.messages.bannedWorld);
        }
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(thief.getUUID());
        if (last != null && cfg.cooldownSeconds > 0
                && now - last < cfg.cooldownSeconds * 1000L) {
            long wait = cfg.cooldownSeconds * 1000L - (now - last);
            return Check.fail(cfg.messages.cooldown
                    .replace("{seconds}", Long.toString((wait + 999) / 1000)));
        }
        if (cfg.dailyLimit > 0 && usedToday(thief.getUUID()) >= cfg.dailyLimit) {
            return Check.fail(cfg.messages.dailyLimit
                    .replace("{limit}", Integer.toString(cfg.dailyLimit)));
        }
        // Tìm người gần nhất (cùng dimension, khoảng cách <= maxDistance, hợp lệ)
        ServerPlayer best = null;
        double bestDist = Double.MAX_VALUE;
        for (ServerPlayer candidate : server.getPlayerList().getPlayers()) {
            if (candidate.getUUID().equals(thief.getUUID())) {
                continue; // không chọn chính mình
            }
            if (candidate.level() != thief.level()) {
                continue; // phải cùng dimension
            }
            if (cfg.excludeBots && RankQuestAPI.permissions().isBot(candidate.getName().getString())) {
                continue;
            }
            double dist = candidate.distanceToSqr(thief);
            if (dist > cfg.maxDistance * cfg.maxDistance) {
                continue;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }
        if (best == null) {
            return Check.fail(cfg.messages.noTarget
                    .replace("{distance}", trim(cfg.maxDistance)));
        }
        return Check.pass(best);
    }

    /**
     * Thử trộm. Quay xác suất tại đây; thành công -> giao dịch ATOMIC qua
     * TransactionService; số tiền random trong [minSteal..maxSteal] và KHÔNG vượt
     * số dư mục tiêu (đọc bất đồng bộ trước khi giao dịch).
     */
    public void attempt(ServerPlayer thief, ServerPlayer target) {
        AnTromConfig cfg = AnTromConfig.get();
        String thiefName = thief.getName().getString();
        String targetName = target.getName().getString();
        boolean success = cfg.successChance > 0
                && RANDOM.nextDouble() * 100.0 < cfg.successChance;
        cooldowns.put(thief.getUUID(), System.currentTimeMillis());
        bumpDaily(thief.getUUID());
        if (!success) {
            if (cfg.notifyThief) {
                thief.sendSystemMessage(Component.literal(cfg.messages.fail
                        .replace("{target}", targetName)));
            }
            if (cfg.notifyTarget) {
                target.sendSystemMessage(Component.literal(cfg.messages.targetAlert
                        .replace("{thief}", thiefName)));
            }
            // v2: THẤT BẠI -> broadcast TOÀN SERVER (kẻ trộm bị nới nhá), có cooldown
            // riêng chống spam khi nhiều người trộm liên tục.
            broadcastFail(cfg, thiefName, targetName);
            return;
        }
        // Số tiền random, không vượt số dư mục tiêu (không cho Point âm)
        long want = cfg.minSteal + (long) (RANDOM.nextDouble()
                * (cfg.maxSteal - cfg.minSteal + 1));
        RankQuestAPI.economyService().getBalanceAsync(
                AccountRef.playerWallet(targetName), balance -> {
                    long amount = want;
                    if (balance == null || balance.signum() <= 0) {
                        if (cfg.notifyThief) {
                            thief.sendSystemMessage(Component.literal(cfg.messages.notEnoughTarget
                                    .replace("{target}", targetName)));
                        }
                        return;
                    }
                    if (balance.compareTo(BigDecimal.valueOf(amount)) < 0) {
                        amount = Math.max(1, balance.longValue());
                    }
                    final long steal = amount;
                    TransactionRequest request = TransactionRequest.builder()
                            .from(AccountRef.playerWallet(targetName))
                            .to(AccountRef.playerWallet(thiefName))
                            .amount(BigDecimal.valueOf(steal))
                            .type(TransactionType.TRANSFER)
                            .taxCategory("none") // trộm không qua thuế - di chuyển nguyên vẹn
                            .reason("antrom.steal")
                            .idempotencyKey("antrom:" + NameKey.of(thiefName) + ":"
                                    + NameKey.of(targetName) + ":" + UUID.randomUUID())
                            .actor(thiefName)
                            .meta("module", "antrom")
                            .build();
                    RankQuestAPI.transactions().executeAsync(request, result -> {
                        if (!result.ok()) {
                            LOGGER.warn("[AnTrom] giao dịch thất bại ({} -> {}): {}",
                                    targetName, thiefName,
                                    result.error() == null ? "?" : result.error());
                            // Thất bại: không thay đổi số dư cả hai bên
                            if (cfg.notifyThief) {
                                thief.sendSystemMessage(Component.literal(cfg.messages.fail
                                        .replace("{target}", targetName)));
                            }
                            return;
                        }
                        if (cfg.notifyThief) {
                            thief.sendSystemMessage(Component.literal(cfg.messages.success
                                    .replace("{point}", Long.toString(steal))
                                    .replace("{target}", targetName)));
                        }
                        if (cfg.notifyTarget) {
                            target.sendSystemMessage(Component.literal(cfg.messages.targetStolen
                                    .replace("{thief}", thiefName)
                                    .replace("{point}", Long.toString(steal))));
                        }
                    });
                });
    }

    /** Broadcast thất bại toàn server (cooldown riêng, mặc định bật). */
    private void broadcastFail(AnTromConfig cfg, String thief, String target) {
        if (!cfg.failBroadcastEnabled) {
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.failBroadcastCooldownSeconds > 0
                && now - lastFailBroadcastMs < cfg.failBroadcastCooldownSeconds * 1000L) {
            return;
        }
        lastFailBroadcastMs = now;
        var server = RankQuestAPI.server();
        if (server == null) {
            return;
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(
                cfg.failBroadcastTemplate
                        .replace("{thief}", thief)
                        .replace("{target}", target)), false);
    }

    // ================= Giới hạn ngày =================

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
                // Ngày mới -> dọn key cũ, đếm lại
                Map<String, Integer> fresh = new ConcurrentHashMap<>();
                fresh.put(today, 1);
                return fresh;
            }
            days.compute(today, (d, c) -> (c == null ? 0 : c) + 1);
            return days;
        });
    }

    /** Số lần đã trộm hôm nay (test/chẩn đoán). */
    public int usedTodayOf(UUID playerId) {
        return usedToday(playerId);
    }

    /** Cooldown còn lại (ms) - test. */
    public long cooldownRemainingMs(UUID playerId) {
        AnTromConfig cfg;
        try {
            cfg = AnTromConfig.get();
        } catch (RuntimeException e) {
            return 0; // unit test / core chua san sang
        }
        Long last = cooldowns.get(playerId);
        if (last == null) {
            return 0;
        }
        return Math.max(0, cfg.cooldownSeconds * 1000L - (System.currentTimeMillis() - last));
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? Long.toString((long) v) : Double.toString(v);
    }
}
