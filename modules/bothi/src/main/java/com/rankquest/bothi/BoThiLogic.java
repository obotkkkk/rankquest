package com.rankquest.bothi;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.api.tax.IncomeSource;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.PointAmount;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Logic bố thí - tách khỏi command để test được.
 *
 * <p>Mọi giao dịch đi qua EconomyCoreApi/TransactionService (TRANSFER + thuế TRANSFER_TAX
 * như /pay) - ATOMIC: thất bại thì không trừ/cộng gì, không broadcast. Không tự tạo
 * Point từ hư không. Cooldown chống spam (theo UUID người gửi).</p>
 */
public final class BoThiLogic {

    /** lastMs theo UUID người gửi. */
    private final ConcurrentHashMap<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    /** lastMs broadcast toàn server (chống spam chat). */
    private long lastBroadcastMs = 0;
    /** Config tiêm vào (unit test) - null = dùng config thật từ disk. */
    private final BoThiConfig cfgOverride;
    /** Predicate "là bot" tiêm vào (unit test) - null = dùng PermissionManager. */
    private final java.util.function.Predicate<String> botPredicate;

    /** Dùng cho server thật: config + permission từ Core. */
    public BoThiLogic() {
        this(null, null);
    }

    /** Dùng cho unit test: config + predicate tự tiêm. */
    public BoThiLogic(BoThiConfig cfg, java.util.function.Predicate<String> isBot) {
        this.cfgOverride = cfg;
        this.botPredicate = isBot;
    }

    private BoThiConfig cfg() {
        return cfgOverride != null ? cfgOverride : BoThiConfig.get();
    }

    private boolean isBot(String name) {
        if (botPredicate != null) {
            return botPredicate.test(name);
        }
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Kết quả kiểm tra đầu vào trước khi giao dịch. */
    public record Check(boolean ok, String error) {
        public static Check pass() {
            return new Check(true, null);
        }

        public static Check fail(String error) {
            return new Check(false, error);
        }
    }

    /**
     * Kiểm tra đầu vào (không DB): tự gửi, bot, số tiền, cooldown.
     *
     * @param senderId   UUID người gửi (cooldown)
     * @param senderName tên người gửi
     * @param targetName tên người nhận (đã chuẩn hoá)
     * @param amount     số Point
     */
    public Check validate(UUID senderId, String senderName, String targetName, long amount) {
        BoThiConfig cfg = cfg();
        if (!cfg.enabled) {
            return Check.fail("Bố thí đang bị tắt trên server này.");
        }
        if (targetName == null || targetName.isBlank()) {
            return Check.fail(cfg.messages.badAmount);
        }
        if (NameKey.same(senderName, targetName)) {
            return Check.fail(cfg.messages.self);
        }
        if (isBot(targetName)) {
            return Check.fail(cfg.messages.bot);
        }
        String amountError = cfg.validateAmount(amount);
        if (amountError != null) {
            return Check.fail(amountError);
        }
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(senderId);
        if (last != null && cfg.cooldownSeconds > 0
                && now - last < cfg.cooldownSeconds * 1000L) {
            long wait = cfg.cooldownSeconds * 1000L - (now - last);
            return Check.fail(cfg.messages.cooldown
                    .replace("{seconds}", Long.toString((wait + 999) / 1000)));
        }
        // Ghi cooldown ngay khi validate pass (chặn spam command); nếu giao dịch
        // thất bại thì execute() sẽ rollback (remove) - không kẹt người chơi.
        cooldowns.put(senderId, now);
        return Check.pass();
    }

    /**
     * Thực hiện giao dịch (bất đồng bộ qua TransactionService). Người nhận phải online
     * (config requireOnline) - không móc tiền từ người offline.
     */
    public void execute(net.minecraft.commands.CommandSourceStack source, ServerPlayer sender,
                        String targetName, long amount, Runnable onSuccess) {
        BoThiConfig cfg = cfg();
        String senderName = sender.getName().getString();
        var server = RankQuestAPI.server();
        ServerPlayer receiver = server == null ? null
                : server.getPlayerList().getPlayerByName(targetName);
        if (receiver == null && cfg.requireOnline) {
            Message.line(source, cfg.messages.offline
                    .replace("{receiver}", targetName));
            return;
        }
        cooldowns.put(sender.getUUID(), System.currentTimeMillis());
        TransactionRequest request = TransactionRequest.builder()
                .from(AccountRef.playerWallet(senderName))
                .to(AccountRef.playerWallet(targetName))
                .amount(BigDecimal.valueOf(amount))
                .type(TransactionType.TRANSFER)
                .taxCategory(TaxCategory.TRANSFER_TAX)
                .reason("player.bothi")
                .idempotencyKey("bothi:" + NameKey.of(senderName) + ":"
                        + NameKey.of(targetName) + ":" + UUID.randomUUID())
                .actor(senderName)
                .meta("income_source", IncomeSource.PLAYER_PAY)
                .meta("module", "bothi")
                .build();
        RankQuestAPI.transactions().executeAsync(request, result -> {
            if (!result.ok()) {
                // THẤT BẠI: không trừ, không cộng, KHÔNG broadcast - rollback cooldown
                cooldowns.remove(sender.getUUID());
                sender.sendSystemMessage(Component.literal(cfg.messages.failed
                        .replace("{error}", result.error() == null ? "?" : result.error())));
                return;
            }
            sender.sendSystemMessage(Component.literal(cfg.messages.success
                    .replace("{point}", PointAmount.format(BigDecimal.valueOf(amount)))
                    .replace("{receiver}", targetName)));
            if (receiver != null) {
                receiver.sendSystemMessage(Component.literal(cfg.messages.received
                        .replace("{giver}", senderName)
                        .replace("{point}", PointAmount.format(BigDecimal.valueOf(amount)))));
            }
            broadcastIfNeeded(senderName, targetName, amount);
            if (onSuccess != null) {
                onSuccess.run();
            }
        });
    }

    /** Broadcast toàn server khi giao dịch thành công (có cooldown riêng, chống spam). */
    private void broadcastIfNeeded(String giver, String receiver, long amount) {
        BoThiConfig cfg = cfg();
        if (!cfg.broadcastEnabled || amount < cfg.broadcastMinPoint) {
            return;
        }
        long now = System.currentTimeMillis();
        if (cfg.broadcastCooldownSeconds > 0 && now - lastBroadcastMs
                < cfg.broadcastCooldownSeconds * 1000L) {
            return;
        }
        lastBroadcastMs = now;
        var server = RankQuestAPI.server();
        if (server == null) {
            return;
        }
        String line = cfg.broadcastTemplate
                .replace("{giver}", giver)
                .replace("{receiver}", receiver)
                .replace("{point}", PointAmount.format(BigDecimal.valueOf(amount)));
        server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
    }

    /** Cooldown còn lại (ms) - test. */
    public long cooldownRemainingMs(UUID playerId) {
        BoThiConfig cfg = cfg();
        Long last = cooldowns.get(playerId);
        if (last == null) {
            return 0;
        }
        long elapsed = System.currentTimeMillis() - last;
        return Math.max(0, cfg.cooldownSeconds * 1000L - elapsed);
    }
}
