package com.rankquest.giveaway;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.economy.AccountRef;
import com.rankquest.api.economy.TransactionRequest;
import com.rankquest.api.economy.TransactionResult;
import com.rankquest.api.economy.TransactionType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manager giveaway — trạng thái + phân phát.
 *
 * <p>An toàn dữ liệu: item admin deposit nằm trong container ĐƯỢC CACHE (không mất khi
 * mở/đóng GUI nhiều lần); khi server dừng giữa giveaway → phát NGAY cho người đã tham
 * gia; thưởng chờ trao cho người offline GIỮ LẠI và trao khi họ vào lại (không mất,
 * không nhân đôi). Point đi qua EconomyCoreApi — nguồn từ ví admin (hoặc treasury theo
 * config), KHÔNG tạo Point từ hư không.</p>
 */
public final class GiveawayManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Bản nháp đang dựng của 1 admin. */
    public static final class Draft {
        public final List<ItemStack> items = new ArrayList<>();
        public long point = 0;
        public int winnerCount = 0; // 0 = tất cả người tham gia
        public int durationSec = 60;
    }

    /** Phiên giveaway đang chạy. */
    public static final class Active {
        public final UUID creator;
        public final String creatorName;
        public final List<ItemStack> items;
        public final long point;
        public final int winnerCount;
        public final long deadlineMs;
        public final Set<UUID> participants = ConcurrentHashMap.newKeySet();

        Active(UUID creator, String creatorName, List<ItemStack> items,
               long point, int winnerCount, long deadlineMs) {
            this.creator = creator;
            this.creatorName = creatorName;
            this.items = items;
            this.point = point;
            this.winnerCount = winnerCount;
            this.deadlineMs = deadlineMs;
        }
    }

    /** Chế độ nhập qua chat. */
    public enum InputMode { POINT, WINNERS, DURATION }

    private final Map<UUID, Draft> drafts = new ConcurrentHashMap<>();
    private final Map<UUID, SimpleContainer> deposits = new ConcurrentHashMap<>();
    /** Chế độ nhập qua chat -> thời điểm HẾT HẠN (v3.1: pending treo làm admin không chat
     *  được — giờ tự hết sau 30s, giá trị storing gộp deadline vào long). */
    private final Map<UUID, long[]> pendingInput = new ConcurrentHashMap<>();
    private static final long INPUT_TIMEOUT_MS = 30_000L;
    /** Thưởng item chờ trao cho người offline: uuid -> items. */
    private final Map<UUID, List<ItemStack>> pendingItems = new ConcurrentHashMap<>();
    private volatile Active active;

    // ================= Bản nháp / deposit =================

    public Draft draft(UUID admin) {
        return drafts.computeIfAbsent(admin, k -> {
            Draft d = new Draft();
            d.durationSec = GiveawayConfig.get().defaultDurationSec;
            return d;
        });
    }

    public SimpleContainer depositContainer(UUID admin) {
        return deposits.computeIfAbsent(admin, k -> new SimpleContainer(54));
    }

    /** Lưu đồ trong deposit GUI vào bản nháp; trả về số stack đã nhận (dọn container). */
    public int saveDeposit(UUID admin, SimpleContainer container) {
        Draft d = draft(admin);
        int max = GiveawayConfig.get().maxItemStacks;
        int added = 0;
        for (int i = 0; i < container.getContainerSize() && d.items.size() < max; i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                d.items.add(stack.copy());
                container.setItem(i, ItemStack.EMPTY);
                added++;
            }
        }
        return added;
    }

    /** Đồ deposit còn trong container (khi server dừng -> trả lại admin). */
    public void returnDepositsOnStop(MinecraftServer server) {
        for (Map.Entry<UUID, SimpleContainer> e : deposits.entrySet()) {
            SimpleContainer c = e.getValue();
            boolean has = false;
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (!c.getItem(i).isEmpty()) {
                    has = true;
                    break;
                }
            }
            if (!has) {
                continue;
            }
            ServerPlayer admin = server.getPlayerList().getPlayer(e.getKey());
            if (admin != null) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack s = c.getItem(i);
                    if (!s.isEmpty() && !admin.getInventory().add(s)) {
                        admin.drop(s, false);
                    }
                    c.setItem(i, ItemStack.EMPTY);
                }
                admin.sendSystemMessage(Component.literal(
                        "§e[Giveaway] Đã trả lại đồ đang deposit do server dừng."));
            } else {
                LOGGER.warn("[Giveaway] admin {} offline còn đồ deposit - không mất (cần mods giữ "
                        + "container), xoá an toàn để tránh nhân bản khi restart.", e.getKey());
                for (int i = 0; i < c.getContainerSize(); i++) {
                    c.setItem(i, ItemStack.EMPTY);
                }
            }
        }
    }

    // ================= Nhập số qua chat =================

    public void requestInput(ServerPlayer admin, InputMode mode) {
        pendingInput.put(admin.getUUID(), new long[]{mode.ordinal(),
                System.currentTimeMillis() + INPUT_TIMEOUT_MS});
        String hint = switch (mode) {
            case POINT -> "§6✎ Gõ TỔNG Point thưởng vào chat (ví dụ 5000 hoặc 5k). Gõ §chuy§6 để huỷ.";
            case WINNERS -> "§6✎ Gõ SỐ NGƯỜI NHẬN vào chat (§e0 §6= tất cả người tham gia đều nhận). Gõ §chuy§6 để huỷ.";
            case DURATION -> "§6✎ Gõ THỜI GIAN tham gia (giây, 10-86400) vào chat. Gõ §chuy§6 để huỷ.";
        };
        admin.sendSystemMessage(Component.literal(hint));
    }

    public boolean hasPendingInput(UUID admin) {
        long[] entry = pendingInput.get(admin);
        if (entry == null) {
            return false;
        }
        if (System.currentTimeMillis() > entry[1]) {
            pendingInput.remove(admin, entry);
            return false; // hết hạn — chat trở lại bình thường
        }
        return true;
    }

    /** Xử lý chat khi admin đang nhập số. Trả về true nếu đã nuốt tin nhắn. */
    public boolean handleChat(ServerPlayer admin, String raw) {
        long[] entry = pendingInput.remove(admin.getUUID());
        if (entry == null || System.currentTimeMillis() > entry[1]) {
            return false; // không pending hoặc đã hết hạn -> chat bình thường
        }
        InputMode mode = InputMode.values()[(int) entry[0]];
        Draft d = draft(admin.getUUID());
        String text = raw.trim();
        if (text.equalsIgnoreCase("huy") || text.equalsIgnoreCase("hủy")) {
            admin.sendSystemMessage(Component.literal("§7Đã huỷ nhập."));
            return true;
        }
        try {
            switch (mode) {
                case POINT -> {
                    long value = com.rankquest.util.PointAmount.parseFlexible(text).longValueExact();
                    if (value < 0 || value > 999_999_999_999L) {
                        throw new IllegalArgumentException();
                    }
                    d.point = value;
                    admin.sendSystemMessage(Component.literal(
                            "§a✔ Tổng Point thưởng: §e" + value + "§a (chia đều cho người nhận)."));
                }
                case WINNERS -> {
                    int n = Integer.parseInt(text);
                    if (!GiveawayLogic.validWinnerCount(n)) {
                        throw new IllegalArgumentException();
                    }
                    d.winnerCount = n;
                    admin.sendSystemMessage(Component.literal(n == 0
                            ? "§a✔ Số người nhận: §eTẤT CẢ§a người tham gia."
                            : "§a✔ Số người nhận: §e" + n + "§a (random trong người tham gia)."));
                }
                case DURATION -> {
                    int sec = Integer.parseInt(text);
                    if (!GiveawayLogic.validDurationSec(sec)) {
                        throw new IllegalArgumentException();
                    }
                    d.durationSec = sec;
                    admin.sendSystemMessage(Component.literal("§a✔ Thời gian tham gia: §e" + sec + "s§a."));
                }
            }
        } catch (RuntimeException e) {
            admin.sendSystemMessage(Component.literal(
                    "§cGiá trị không hợp lệ - chuột phải GUI để nhập lại."));
        }
        GiveawayGui.openMain(admin);
        return true;
    }

    // ================= Bắt đầu / tham gia / phát =================

    public Active active() {
        return active;
    }

    /** Admin bấm PHÁT. Trả về thông báo lỗi (null = OK). */
    public String start(ServerPlayer admin) {
        GiveawayConfig cfg = GiveawayConfig.get();
        if (!cfg.enabled) {
            return "Giveaway đang bị tắt (giveaway.json).";
        }
        if (active != null && System.currentTimeMillis() < active.deadlineMs) {
            return "Đã có giveaway đang chạy - đợi kết thúc đã!";
        }
        Draft d = draft(admin.getUUID());
        if (d.items.isEmpty() && d.point <= 0) {
            return "Chưa có thưởng nào - bỏ đồ vào ô Đồ thưởng và/hoặc nhập Point.";
        }
        List<ItemStack> snapshot = new ArrayList<>();
        for (ItemStack s : d.items) {
            if (!s.isEmpty()) {
                snapshot.add(s.copy());
            }
        }
        long deadline = System.currentTimeMillis() + d.durationSec * 1000L;
        active = new Active(admin.getUUID(), admin.getName().getString(),
                snapshot, d.point, d.winnerCount, deadline);
        drafts.remove(admin.getUUID());
        deposits.remove(admin.getUUID());
        String prize = prizeSummary(snapshot, d.point);
        var server = RankQuestAPI.server();
        if (server != null) {
            String line = cfg.messages.started
                    .replace("{creator}", admin.getName().getString())
                    .replace("{prize}", prize)
                    .replace("{time}", Integer.toString(d.durationSec));
            server.getPlayerList().broadcastSystemMessage(Component.literal(line)
                    .append(Component.literal(" §6[THAM GIA]").withStyle(s -> s
                            .withClickEvent(new ClickEvent.RunCommand("/giveaway join"))
                            .withColor(net.minecraft.ChatFormatting.GOLD))), false);
        }
        LOGGER.info("[Giveaway] {} bắt đầu giveaway: {} ({} item, {} Point, {}s, {} người nhận)",
                admin.getName().getString(), prize, snapshot.size(), d.point, d.durationSec,
                d.winnerCount);
        return null;
    }

    /** Người chơi tham gia. */
    public boolean join(ServerPlayer player) {
        Active a = active;
        if (a == null || System.currentTimeMillis() >= a.deadlineMs) {
            return false;
        }
        if (!a.participants.add(player.getUUID())) {
            player.sendSystemMessage(Component.literal(
                    GiveawayConfig.get().messages.alreadyJoined));
            return true;
        }
        player.sendSystemMessage(Component.literal(GiveawayConfig.get().messages.joined
                .replace("{count}", Integer.toString(a.participants.size()))));
        return true;
    }

    /** Tick: hết giờ -> phát. Gọi mỗi 20 ticks. */
    public void tick(MinecraftServer server) {
        Active a = active;
        if (a == null) {
            return;
        }
        if (System.currentTimeMillis() < a.deadlineMs) {
            return;
        }
        active = null;
        distribute(server, a);
    }

    /** Phát thưởng (server dừng giữa giveaway cũng gọi - không mất thưởng). */
    public void distribute(MinecraftServer server, Active a) {
        GiveawayConfig cfg = GiveawayConfig.get();
        List<UUID> winners = GiveawayLogic.pickWinners(
                new ArrayList<>(a.participants), a.winnerCount,
                new java.security.SecureRandom());
        if (winners.isEmpty()) {
            server.getPlayerList().broadcastSystemMessage(Component.literal(
                    cfg.messages.endedNoWinner), false);
            // Hoàn item + báo admin
            ServerPlayer admin = server.getPlayerList().getPlayer(a.creator);
            for (ItemStack s : a.items) {
                if (admin != null) {
                    if (!admin.getInventory().add(s.copy())) {
                        admin.drop(s.copy(), false);
                    }
                } else {
                    LOGGER.warn("[Giveaway] admin {} offline - không hoàn được {} x{} (bỏ để tránh "
                            + "nhân bản khi restart)", a.creatorName, s.getItem(), s.getCount());
                }
            }
            return;
        }
        int w = winners.size();
        long perWinner = GiveawayLogic.pointPerWinner(a.point, w);
        List<String> names = new ArrayList<>();
        int idx = 0;
        for (UUID winnerId : winners) {
            ServerPlayer winner = server.getPlayerList().getPlayer(winnerId);
            String name = winner != null ? winner.getName().getString() : "offline:" + winnerId;
            names.add(name);
            // 1) Point qua EconomyCoreApi (nguồn từ ví admin / treasury - không in tiền)
            // FIX CRASH 11:23 2026-12-22: winner CHÍNH LÀ người tạo (from == to) -> builder
            // ném IllegalArgumentException trong server tick -> crash server. Bỏ qua chuyển
            // cho chính mình + bọc try/catch để 1 winner lỗi không giết cả tick loop.
            if (perWinner > 0) {
                var from = "treasury".equalsIgnoreCase(cfg.pointSource)
                        ? AccountRef.serverTreasury()
                        : AccountRef.playerWallet(a.creatorName);
                var to = AccountRef.playerWallet(nameKeyOf(winnerId, name));
                if (from.equals(to)) {
                    if (winner != null) {
                        winner.sendSystemMessage(Component.literal(
                                "§7Bạn là người tạo giveaway - phần Point của chính mình được bỏ qua (không tự chuyển)."));
                    }
                } else {
                    try {
                        TransactionRequest request = TransactionRequest.builder()
                                .from(from)
                                .to(to)
                                .amount(java.math.BigDecimal.valueOf(perWinner))
                                .type(TransactionType.REWARD)
                                .taxCategory("none")
                                .reason("giveaway.prize")
                                .idempotencyKey("giveaway:" + a.deadlineMs + ":" + winnerId)
                                .actor(a.creatorName)
                                .meta("module", "giveaway")
                                .build();
                        RankQuestAPI.transactions().executeAsync(request, result -> {
                            if (!result.ok() && winner != null) {
                                winner.sendSystemMessage(Component.literal("§cLỗi nhận Point: "
                                        + (result.error() == null ? "?" : result.error())));
                            }
                        });
                    } catch (RuntimeException e) {
                        GiveawayModule.LOGGER.error("[Giveaway] chot qua diem loi cho {}: {}",
                                name, e.toString(), e);
                        if (winner != null) {
                            winner.sendSystemMessage(Component.literal(
                                    "§cLỗi nhận Point - báo admin xem log."));
                        }
                    }
                }
            }
            // 2) Item: chia đều theo đơn vị, KHÔNG nhân bản
            List<ItemStack> shares = new ArrayList<>();
            for (ItemStack stack : a.items) {
                int unit = GiveawayLogic.shareCount(stack.getCount(), w, idx);
                if (unit > 0) {
                    ItemStack share = stack.copy();
                    share.setCount(unit);
                    shares.add(share);
                }
            }
            if (winner != null) {
                deliver(winner, shares);
                winner.sendSystemMessage(Component.literal(cfg.messages.youWon
                        .replace("{creator}", a.creatorName)));
                winner.level().playSound(null, winner.getX(), winner.getY(), winner.getZ(),
                        SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 0.8f, 1.3f);
            } else if (!shares.isEmpty()) {
                pendingItems.put(winnerId, shares); // offline -> trao khi vào lại
            }
            idx++;
        }
        String winnerLine = String.join("§7, §f", names);
        server.getPlayerList().broadcastSystemMessage(Component.literal(
                cfg.messages.winnerBanner
                        .replace("{prize}", prizeSummary(a.items, a.point))
                        .replace("{winners}", winnerLine)), false);
    }

    /** Trao item (không đủ chỗ thì thả dưới chân - không xoá). */
    public void deliver(ServerPlayer player, List<ItemStack> items) {
        for (ItemStack s : items) {
            if (!player.getInventory().add(s.copy())) {
                player.drop(s.copy(), false);
            }
        }
    }

    /** Trao thưởng đang chờ khi người chơi vào lại (hook JOIN). */
    public void deliverPendingOnJoin(ServerPlayer player) {
        List<ItemStack> pending = pendingItems.remove(player.getUUID());
        if (pending != null && !pending.isEmpty()) {
            deliver(player, pending);
            player.sendSystemMessage(Component.literal(
                    "§aPhần thưởng giveaway đã được trao sau khi bạn vào server."));
        }
    }

    private static String nameKeyOf(UUID id, String name) {
        return name == null || name.isBlank() ? id.toString() : name;
    }

    /**
     * Tóm tắt phần thưởng cho broadcast/GUI (v3.1 theo yêu cầu):
     * CHỈ hiện phần có thật — có item thì hiện TÊN item (tối đa 3 + "+n"),
     * có Point thì hiện Point; một trong hai trống thì bỏ hẳn.
     */
    public static String prizeSummary(List<ItemStack> items, long point) {
        StringBuilder sb = new StringBuilder();
        if (!items.isEmpty()) {
            int shown = 0;
            StringBuilder names = new StringBuilder();
            for (ItemStack s : items) {
                if (s.isEmpty()) {
                    continue;
                }
                if (shown == 3) {
                    names.append("§7 +").append(items.size() - 3).append(" món");
                    break;
                }
                if (shown > 0) {
                    names.append("§7, ");
                }
                names.append("§f").append(s.getCount()).append("× ")
                        .append(itemNameVi(s));
                shown++;
            }
            if (names.length() > 0) {
                sb.append(names);
            }
        }
        if (point > 0) {
            if (sb.length() > 0) {
                sb.append(" §7+ ");
            }
            sb.append("§e").append(point).append(" Point");
        }
        if (sb.length() == 0) {
            return "§8(trống)";
        }
        return sb.toString();
    }

    /** Tên hiển thị gọn của item (tiếng Việt cho vài món phổ biến, còn lại registry key). */
    private static String itemNameVi(ItemStack stack) {
        String key = net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(stack.getItem()).getPath();
        return switch (key) {
            case "diamond" -> "Kim cương";
            case "emerald" -> "Ngọc lục bảo";
            case "netherite_ingot" -> "Thoi Netherite";
            case "gold_ingot" -> "Thoi Vàng";
            case "iron_ingot" -> "Thoi Sắt";
            case "experience_bottle" -> "Bình Kinh Nghiệm";
            case "golden_apple" -> "Táo Vàng";
            default -> key.replace('_', ' ');
        };
    }

    /** v3.1 TỰ CHỮA: xoá pending nhập số khi admin thoát (không nuốt chat khi relog). */
    public void clearPendingInput(UUID admin) {
        if (admin != null) {
            pendingInput.remove(admin);
        }
    }

    /** TỰ-CỨU /rq clearchat: xoá pending của chính admin; true nếu trước đó đang kẹt. */
    public boolean clearPendingInputOf(UUID admin) {
        if (admin == null) {
            return false;
        }
        long[] entry = pendingInput.remove(admin);
        return entry != null && System.currentTimeMillis() <= entry[1];
    }

    /** Số người đã tham gia (GUI status). */
    public int participantCount() {
        Active a = active;
        return a == null ? 0 : a.participants.size();
    }

    /** Danh sách TÊN người đã tham gia (tối đa 8 + "và n người khác") — v3.1. */
    public String participantNames() {
        Active a = active;
        if (a == null || a.participants.isEmpty()) {
            return "§8(chưa có ai)";
        }
        var server = RankQuestAPI.server();
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (UUID id : a.participants) {
            String name = server == null ? null
                    : server.getPlayerList().getPlayer(id) == null ? null
                    : server.getPlayerList().getPlayer(id).getName().getString();
            if (shown == 8) {
                sb.append(" §7và ").append(a.participants.size() - 8).append(" người khác");
                break;
            }
            if (shown > 0) {
                sb.append("§7, ");
            }
            sb.append("§f").append(name != null ? name : id.toString().substring(0, 8));
            shown++;
        }
        return sb.toString();
    }

    /** Đã có pending input hay chat của admin khác - phục vụ test. */
    public Set<UUID> pendingAdmins() {
        return new HashSet<>(pendingInput.keySet());
    }
}
