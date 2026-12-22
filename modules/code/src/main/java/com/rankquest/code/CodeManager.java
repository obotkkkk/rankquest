package com.rankquest.code;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import com.rankquest.giveaway.GiveawayLogic;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager code: tạo / xoá / claim.
 *
 * <p>An toàn (đã chốt): Point chia đều từ VÍ NGƯỜI TẠO lúc claim qua EconomyCoreApi
 * (idempotency key riêng — không double); item chia đều theo đơn vị KHÔNG nhân bản;
 * mỗi người nhận mỗi mã ĐÚNG 1 LẦN (recordClaim INSERT OR IGNORE); mã lưu DB.</p>
 */
public final class CodeManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Chống đoán mã: thời điểm 5 lần /code gần nhất của mỗi người (cửa sổ 60s). */
    private final Map<UUID, java.util.Deque<Long>> guessAttempts = new ConcurrentHashMap<>();
    private static final int MAX_ATTEMPTS_PER_MIN = 5;

    /** Admin đang nhập số Point (uuid -> deadline). */
    private final Map<UUID, long[]> pendingPoint = new ConcurrentHashMap<>();
    /** Admin đang nhập số người nhận. */
    private final Map<UUID, long[]> pendingMax = new ConcurrentHashMap<>();
    private static final long INPUT_TIMEOUT_MS = 30_000L;

    private final CodeStore store;

    public CodeManager(com.rankquest.db.DatabaseManager db) {
        this.store = new CodeStore(db);
    }

    public CodeStore store() {
        return store;
    }

    // ================= nhập số qua chat =================

    public void requestPointInput(UUID admin, String code) {
        pendingPoint.put(admin, new long[]{System.currentTimeMillis() + INPUT_TIMEOUT_MS});
        ServerPlayer p = onlineOf(admin);
        if (p != null) {
            p.sendSystemMessage(Component.literal(
                    "§6✎ Gõ TỔNG Point cho mã §f" + code + "§6 vào chat (5k, 1.5m…). Gõ §chuy§6 để huỷ. Tự hết 30s."));
        }
    }

    public void requestMaxInput(UUID admin, String code) {
        pendingMax.put(admin, new long[]{System.currentTimeMillis() + INPUT_TIMEOUT_MS});
        ServerPlayer p = onlineOf(admin);
        if (p != null) {
            p.sendSystemMessage(Component.literal(
                    "§6✎ Gõ SỐ NGƯỜI NHẬN cho mã §f" + code + "§6 (0 = không giới hạn - chỉ nên dùng khi không có đồ). Tự hết 30s."));
        }
    }

    public boolean hasPending(UUID admin) {
        return isLive(pendingPoint, admin) || isLive(pendingMax, admin);
    }

    private static boolean isLive(Map<UUID, long[]> map, UUID id) {
        long[] e = map.get(id);
        if (e == null) {
            return false;
        }
        if (System.currentTimeMillis() > e[0]) {
            map.remove(id, e);
            return false;
        }
        return true;
    }

    /** Chat khi admin đang nhập — true nếu đã nuốt (CHỈ khi nuốt, không bao giờ chặn chat thường). */
    public boolean handleChat(ServerPlayer admin, String raw) {
        if (isLive(pendingPoint, admin.getUUID())) {
            long[] e = pendingPoint.remove(admin.getUUID());
            try {
                long v = com.rankquest.util.PointAmount.parseFlexible(raw.trim()).longValueExact();
                if (v < 0 || v > 999_999_999_999L) {
                    throw new IllegalArgumentException();
                }
                CodeGui.setDraft(admin.getUUID(), v, CodeGui.draft(admin.getUUID())[1]);
                admin.sendSystemMessage(Component.literal("§a✔ Tổng Point: §e" + v));
            } catch (RuntimeException ex) {
                admin.sendSystemMessage(Component.literal("§cSố không hợp lệ - bấm GUI nhập lại."));
            }
            CodeGui.openMain(admin, currentCodeOf(admin.getUUID()));
            return true;
        }
        if (isLive(pendingMax, admin.getUUID())) {
            pendingMax.remove(admin.getUUID());
            try {
                int v = Integer.parseInt(raw.trim());
                if (v < 0 || v > 10_000) {
                    throw new IllegalArgumentException();
                }
                CodeGui.setDraft(admin.getUUID(), CodeGui.draft(admin.getUUID())[0], v);
                admin.sendSystemMessage(Component.literal(v == 0
                        ? "§a✔ Số người nhận: KHÔNG GIỚI HẠN (chỉ Point)"
                        : "§a✔ Số người nhận: §e" + v));
            } catch (RuntimeException ex) {
                admin.sendSystemMessage(Component.literal("§cSố không hợp lệ - bấm GUI nhập lại."));
            }
            CodeGui.openMain(admin, currentCodeOf(admin.getUUID()));
            return true;
        }
        return false;
    }

    /** Mã admin đang dựng (lưu tạm trong draft max để mở lại GUI đúng mã). */
    private static final Map<UUID, String> DRAFT_CODE = new ConcurrentHashMap<>();

    public String currentCodeOf(UUID admin) {
        return DRAFT_CODE.getOrDefault(admin, "");
    }

    public void setCurrentCode(UUID admin, String code) {
        DRAFT_CODE.put(admin, code);
    }

    // ================= tạo / xoá =================

    /** Tạo mã — trả về lỗi (null = OK). */
    public String createCode(String code, ServerPlayer creator, long point, int maxClaims, String itemsSnbt) {
        CodeConfig cfg = CodeConfig.get();
        if (!cfg.enabled) {
            return "Module Code đang tắt.";
        }
        String normalized = normalize(code);
        if (normalized == null) {
            return "Mã chỉ gồm a-z 0-9 _ - (2-24 ký tự).";
        }
        if (hasItems(itemsSnbt) && maxClaims <= 0) {
            return "Có đồ thưởng thì phải đặt số người nhận >= 1 (để chia đồ, không nhân bản).";
        }
        try {
            boolean ok = store.insert(new CodeStore.Reward(normalized,
                    creator.getName().getString(), point, maxClaims, itemsSnbt,
                    System.currentTimeMillis()));
            if (!ok) {
                return "Mã '" + normalized + "' đã tồn tại rồi.";
            }
        } catch (Exception e) {
            LOGGER.error("[Code] tạo mã lỗi: {}", e.toString());
            return "Lỗi DB - thử lại sau.";
        }
        LOGGER.info("[Code] {} tạo mã '{}' ({} Point, {} người, {} item)",
                creator.getName().getString(), normalized, point, maxClaims,
                hasItems(itemsSnbt) ? "có" : "không");
        return null;
    }

    /** Xoá mã — hoàn item CHƯA nhận cho người tạo (phải online). */
    public String deleteCode(String code, ServerPlayer admin) {
        try {
            var reward = store.find(normalize(code));
            if (reward.isEmpty()) {
                return "Mã không tồn tại.";
            }
            var r = reward.get();
            int claims = store.claimCount(r.code());
            // Hoàn phần item chưa nhận cho admin (đang online)
            List<ItemStack> items = CodeItems.decodeAll(r.itemsSnbt());
            int remainingShares = r.maxClaims() <= 0 ? 0 : Math.max(0, r.maxClaims() - claims);
            if (!items.isEmpty() && remainingShares > 0) {
                for (ItemStack stack : items) {
                    ItemStack back = stack.copy();
                    int total = back.getCount();
                    int claimedUnits = 0;
                    for (int i = 0; i < claims; i++) {
                        claimedUnits += GiveawayLogic.shareCount(total, r.maxClaims(), i);
                    }
                    back.setCount(Math.max(0, total - claimedUnits));
                    if (!back.isEmpty() && !admin.getInventory().add(back)) {
                        admin.drop(back, false);
                    }
                }
            }
            store.delete(r.code());
            LOGGER.info("[Code] {} xoá mã '{}' ({} lượt đã nhận)", admin.getName().getString(),
                    r.code(), claims);
            return null;
        } catch (Exception e) {
            LOGGER.error("[Code] xoá mã lỗi: {}", e.toString());
            return "Lỗi DB - thử lại sau.";
        }
    }

    // ================= claim =================

    /** Người chơi nhận quà bằng /code <mã>. */
    public void claim(ServerPlayer player, String rawCode) {
        CodeConfig cfg = CodeConfig.get();
        if (!cfg.enabled) {
            player.sendSystemMessage(Component.literal(cfg.messages.prefix + "§cModule đang tắt."));
            return;
        }
        String code = normalize(rawCode);
        if (code == null) {
            player.sendSystemMessage(Component.literal(cfg.messages.prefix + "§cMã không hợp lệ."));
            return;
        }
        UUID pid = player.getUUID();
        String pname = player.getName().getString();
        // Chống spam/đoán mã: tối đa 5 lần /code trong 60 giây mỗi người
        long wait = guessWaitMs(pid);
        if (wait > 0) {
            player.sendSystemMessage(Component.literal(cfg.messages.prefix
                    + "§cBạn thử quá nhanh - đợi §e" + ((wait + 999) / 1000) + "s§c nữa."));
            return;
        }
        noteAttempt(pid);
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            player.sendSystemMessage(Component.literal(cfg.messages.prefix + "§cHệ thống chưa sẵn sàng."));
            return;
        }
        db.async("code.claim." + pname, () -> {
            try {
                var reward = store.find(code);
                if (reward.isEmpty()) {
                    post(player, cfg.messages.notFound.replace("{code}", code));
                    return;
                }
                var r = reward.get();
                if (store.hasClaimed(code, pid.toString())) {
                    post(player, cfg.messages.used);
                    return;
                }
                int claims = store.claimCount(code);
                if (r.maxClaims() > 0 && claims >= r.maxClaims()) {
                    post(player, cfg.messages.limit
                            .replace("{code}", code)
                            .replace("{claims}", Integer.toString(claims))
                            .replace("{max}", Integer.toString(r.maxClaims())));
                    return;
                }
                // Kiểm ví người tạo trước (tránh claim mà không trả được Point)
                long perPoint = GiveawayLogic.pointPerWinner(r.point(),
                        r.maxClaims() > 0 ? r.maxClaims() : Math.max(1, claims + 1));
                var from = "treasury".equalsIgnoreCase(cfg.pointSource)
                        ? AccountRef.serverTreasury()
                        : AccountRef.playerWallet(r.creator());
                if (perPoint > 0) {
                    var balance = RankQuestAPI.economyService().getBalance(from);
                    if (balance == null || balance.compareTo(BigDecimal.valueOf(perPoint)) < 0) {
                        post(player, "§cMã tạm thời không nhận được (nguồn Point thiếu) - báo admin.");
                        return;
                    }
                }
                // Chốt lượt nhận (INSERT OR IGNORE — chống double-claim race)
                if (!store.recordClaim(code, pid.toString(), pname)) {
                    post(player, cfg.messages.used);
                    return;
                }
                // Trao thưởng trên server thread
                List<ItemStack> items = CodeItems.decodeAll(r.itemsSnbt());
                int myIndex = store.claimCount(code) - 1; // vị trí của claim vừa ghi
                var server = RankQuestAPI.server();
                if (server == null) {
                    return;
                }
                server.execute(() -> {
                    List<ItemStack> shares = new java.util.ArrayList<>();
                    if (r.maxClaims() > 0) {
                        for (ItemStack stack : items) {
                            int unit = GiveawayLogic.shareCount(stack.getCount(), r.maxClaims(), myIndex);
                            if (unit > 0) {
                                ItemStack share = stack.copy();
                                share.setCount(unit);
                                shares.add(share);
                            }
                        }
                    } else {
                        // Không giới hạn + KHÔNG item mới cho full set (item-only code bắt buộc có max)
                        shares.addAll(items.stream().map(ItemStack::copy).toList());
                    }
                    for (ItemStack s : shares) {
                        if (!player.getInventory().add(s.copy())) {
                            player.drop(s.copy(), false);
                        }
                    }
                    if (perPoint > 0) {
                        // FIX: người tạo tự claim mã của chính mình (from == to) -> bỏ qua chuyển,
                        // tránh IllegalArgumentException làm crash server thread.
                        var to = AccountRef.playerWallet(pname);
                        if (from.equals(to)) {
                            player.sendSystemMessage(Component.literal(
                                    "§7Bạn là người tạo mã - phần Point tự nhận được bỏ qua."));
                            return;
                        }
                        TransactionRequest request = TransactionRequest.builder()
                                .from(from)
                                .to(to)
                                .amount(BigDecimal.valueOf(perPoint))
                                .type(TransactionType.REWARD)
                                .taxCategory("none")
                                .reason("code.reward")
                                .idempotencyKey("code:" + code + ":" + pid)
                                .actor(r.creator())
                                .meta("module", "code")
                                .build();
                        RankQuestAPI.transactions().executeAsync(request, (TransactionResult result) -> {
                            if (!result.ok()) {
                                player.sendSystemMessage(Component.literal(cfg.messages.failed
                                        .replace("{error}", result.error() == null ? "?" : result.error())));
                            }
                        });
                    }
                    player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.7f, 1.4f);
                    player.sendSystemMessage(Component.literal(cfg.messages.success
                            .replace("{code}", code)
                            .replace("{prize}", com.rankquest.giveaway.GiveawayManager.prizeSummary(shares, perPoint))));
                    LOGGER.info("[Code] {} nhận mã '{}' ({} item, {} Point)",
                            pname, code, shares.size(), perPoint);
                });
            } catch (Exception e) {
                LOGGER.error("[Code] claim lỗi: {}", e.toString());
                post(player, cfg.messages.failed.replace("{error}", e.toString()));
            }
        });
    }

    /** Số ms còn phải chờ trước lần /code tiếp theo (0 = được thử). */
    /** /code (không đối số): hiện danh sách mã còn nhận được cho người này,
     *  bấm vào dòng = chạy /code <mã> luôn. */
    public void listAvailable(ServerPlayer player) {
        var db = RankQuestAPI.database();
        if (db == null || !db.isReady()) {
            player.sendSystemMessage(Component.literal(CodeConfig.get().messages.prefix + "§cHệ thống chưa sẵn sàng."));
            return;
        }
        UUID pid = player.getUUID();
        String pname = player.getName().getString();
        db.async("code.list." + pname, () -> {
            try {
                java.util.List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
                int shown = 0;
                for (var r : store.listAll()) {
                    int claims = store.claimCount(r.code());
                    boolean full = r.maxClaims() > 0 && claims >= r.maxClaims();
                    if (full || store.hasClaimed(r.code(), pid.toString())) {
                        continue;
                    }
                    shown++;
                    long per = GiveawayLogic.pointPerWinner(r.point(),
                            r.maxClaims() > 0 ? r.maxClaims() : Math.max(1, claims + 1));
                    String prize = com.rankquest.giveaway.GiveawayManager.prizeSummary(
                            CodeItems.decodeAll(r.itemsSnbt()), per);
                    var line = net.minecraft.network.chat.Component.literal(
                            "§6[CODE] §e" + r.code() + " §7- " + prize + " §8(" + claims + "/"
                                    + (r.maxClaims() == 0 ? "∞" : r.maxClaims()) + " lượt)");
                    line.setStyle(line.getStyle()
                            .withClickEvent(new net.minecraft.network.chat.ClickEvent.RunCommand("/code " + r.code()))
                            .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(
                                    net.minecraft.network.chat.Component.literal("§aBấm để nhận: /code " + r.code()))));
                    lines.add(line);
                }
                var server = RankQuestAPI.server();
                if (server == null) {
                    return;
                }
                final int fShown = shown;
                server.execute(() -> {
                    if (fShown == 0) {
                        player.sendSystemMessage(Component.literal(
                                CodeConfig.get().messages.prefix + "§7Hiện không có mã nào bạn có thể nhận."));
                        return;
                    }
                    player.sendSystemMessage(Component.literal("§6§l✦ MÃ CODE ĐANG CÓ (" + fShown + ") — bấm để nhận ✦"));
                    for (var l : lines) {
                        player.sendSystemMessage(l);
                    }
                });
            } catch (Exception e) {
                LOGGER.error("[Code] list lỗi: {}", e.toString());
            }
        });
    }

    private long guessWaitMs(UUID pid) {
        var dq = guessAttempts.computeIfAbsent(pid, k -> new java.util.concurrent.ConcurrentLinkedDeque<>());
        long now = System.currentTimeMillis();
        long windowStart = now - 60_000L;
        int inWindow = 0;
        for (Long t : dq) {
            if (t >= windowStart) {
                inWindow++;
            }
        }
        if (inWindow < MAX_ATTEMPTS_PER_MIN) {
            return 0;
        }
        Long oldest = dq.peekFirst();
        return oldest == null ? 0 : (oldest + 60_000L - now);
    }

    private void noteAttempt(UUID pid) {
        var dq = guessAttempts.computeIfAbsent(pid, k -> new java.util.concurrent.ConcurrentLinkedDeque<>());
        long now = System.currentTimeMillis();
        dq.addLast(now);
        while (!dq.isEmpty() && dq.peekFirst() < now - 60_000L) {
            dq.pollFirst();
        }
    }

    private static void post(ServerPlayer player, String msg) {
        var server = RankQuestAPI.server();
        if (server != null) {
            server.execute(() -> player.sendSystemMessage(Component.literal(msg)));
        }
    }

    private static ServerPlayer onlineOf(UUID id) {
        var server = RankQuestAPI.server();
        return server == null ? null : server.getPlayerList().getPlayer(id);
    }

    /** Chuẩn hoá mã: a-z 0-9 _ - (2-24 ký tự); sai -> null. */
    static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().toLowerCase(java.util.Locale.ROOT);
        return s.matches("[a-z0-9_-]{2,24}") ? s : null;
    }

    private static boolean hasItems(String snbt) {
        return snbt != null && !snbt.isBlank();
    }
}
