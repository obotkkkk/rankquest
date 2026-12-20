package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>Thẻ đổi tên Pet</b> (Shop VIP bán) - luồng dùng đúng spec:
 *
 * <ol>
 *   <li>Chuột phải thẻ -> nhập tên vào chat (gõ {@code huy} để huỷ).</li>
 *   <li>Tên ghi lên THẺ (custom_data) - chuột phải lần nữa nhập tên khác, CHƯA tiêu thẻ.</li>
 *   <li>Shift + chuột phải vào Pet CỦA CHÍNH MÌNH đang triệu hồi -> áp tên: ghi DB
 *       theo UUID pet trước, thành công mới tiêu 1 thẻ, cập nhật tên entity NGAY.</li>
 * </ol>
 *
 * <p>An toàn: chỉ đổi tên pet có tag chủ là chính mình (server-side); DB thất bại
 * thì KHÔNG tiêu thẻ; chặn spam bằng cờ busy theo UUID; tên được làm sạch
 * (≤32 ký tự nhìn thấy, không rỗng, &-màu + hex &#RRGGBB, unicode/icon).</p>
 */
public final class GpNameCard {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Player đang chờ nhập tên trên chat -> thời điểm HẾT HẠN (ms).
     *  v3.1 FIX "tự nhiên không chat được": pending cũ KHÔNG hết hạn — admin/ player mở
     *  nhập rồi quên là MỌI tin nhắn bị nuốt vĩnh viễn. Giờ tự hết sau 30s. */
    private static final Map<UUID, Long> PENDING = new ConcurrentHashMap<>();
    private static final long PENDING_TIMEOUT_MS = 30_000L;
    /** Player đang xử lý đổi tên (chống double-click tiêu 2 thẻ). */
    private static final Map<UUID, Boolean> BUSY = new ConcurrentHashMap<>();

    private GpNameCard() {
    }

    /** Đăng ký listener chat (gọi 1 lần trong onInitialize). */
    public static void register() {
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            try {
                return allowChat(message, sender);
            } catch (RuntimeException e) {
                LOGGER.warn("[GachaPet] loi xu ly ten the: {}", e.toString());
                return true;
            }
        });
    }

    // ================= Bước 1+3: nhập tên lên thẻ =================

    /** Chuột phải cầm thẻ -> vào chế độ nhập tên. */
    public static void handleUse(ServerPlayer player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!GpItems.isPetNameCard(stack)) {
            return;
        }
        if (isPending(player.getUUID())) {
            player.sendSystemMessage(Component.literal(
                    "§eBạn đang nhập tên rồi - gõ tên vào chat (hoặc §chuy§e để huỷ). Tự hết sau 30s."));
            return;
        }
        PENDING.put(player.getUUID(), System.currentTimeMillis() + PENDING_TIMEOUT_MS);
        player.sendSystemMessage(Component.literal(
                "§6✎ Gõ tên muốn đặt cho Pet vào chat (tối đa 32 ký tự, hỗ trợ &a &b &c &6, &#FFAA00)."));
        player.sendSystemMessage(Component.literal("§7Gõ §chuy§7 để huỷ. Tên chỉ lưu trên THẺ -"
                + " Shift + chuột phải vào Pet để áp dụng (mới tiêu thẻ)."));
    }

    private static boolean isPending(UUID id) {
        Long deadline = PENDING.get(id);
        if (deadline == null) {
            return false;
        }
        if (System.currentTimeMillis() > deadline) {
            PENDING.remove(id, deadline);
            return false; // hết hạn - chat trở lại bình thường
        }
        return true;
    }

    private static boolean allowChat(net.minecraft.network.chat.PlayerChatMessage message,
                                    ServerPlayer sender) {
        UUID id = sender.getUUID();
        if (!isPending(id)) {
            LOGGER.info("[CHATDBG gachapet] {} -> khong pending, passthrough",
                    sender.getName().getString());
            return true; // không pending (hoặc đã hết hạn) -> chat bình thường
        }
        LOGGER.info("[CHATDBG gachapet] {} -> PENDING nhap ten the, NUOT chat",
                sender.getName().getString());
        PENDING.remove(id);
        LOGGER.info("[GachaPet] nuot chat cua {} (dang nhap ten the - pending co han 30s).",
                sender.getName().getString());
        String raw = message.signedContent();
        ItemStack hand = sender.getMainHandItem();
        if (!GpItems.isPetNameCard(hand)) {
            hand = sender.getOffhandItem();
        }
        if ("huy".equalsIgnoreCase(raw.trim()) || "hủy".equalsIgnoreCase(raw.trim())) {
            sender.sendSystemMessage(Component.literal("§7Đã huỷ nhập tên."));
            return false;
        }
        if (hand == null || !GpItems.isPetNameCard(hand)) {
            LOGGER.info("[GachaPet] nuot chat cua {} (nhap ten the) - khong con cam the -> huỷ pending.",
                    sender.getName().getString());
            sender.sendSystemMessage(Component.literal(
                    "§cBạn không còn cầm Thẻ đổi tên Pet - tên chưa lưu."));
            return false;
        }
        String cleaned = sanitizeName(raw);
        if (cleaned == null) {
            sender.sendSystemMessage(Component.literal(
                    "§cTên không hợp lệ (rỗng / quá 32 ký tự hiển thị). Thử lại: chuột phải thẻ."));
            return false;
        }
        GpItems.setCardTypedName(hand, cleaned);
        sender.sendSystemMessage(Component.literal(
                "§a✔ Đã ghi tên lên thẻ: " + cleaned + "§a. Shift + chuột phải vào Pet để áp dụng."));
        return false; // nuốt chat - không broadcast tên ra server
    }

    // ================= Bước 2: áp tên lên pet (Shift + chuột phải) =================

    /**
     * Gọi từ UseEntityCallback TRƯỚC handleRideClick.
     *
     * @return true nếu sự kiện đã được xử lý (SUCCESS), false để các handler khác chạy.
     */
    public static boolean handleEntityClick(ServerPlayer player, Entity entity, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!GpItems.isPetNameCard(stack)) {
            return false;
        }
        if (!player.isShiftKeyDown()) {
            if (entity.getTags().contains(GpPetController.TAG_PET_ID)) {
                player.sendSystemMessage(Component.literal(
                        "§eShift + chuột phải vào Pet để đổi tên bằng thẻ này."));
            }
            return false;
        }
        String typed = GpItems.cardTypedName(stack);
        if (typed == null || typed.isBlank()) {
            player.sendSystemMessage(Component.literal(
                    "§cThẻ chưa có tên - chuột phải thẻ để nhập tên trước."));
            return true;
        }
        if (!entity.getTags().contains(GpPetController.TAG_PET_ID)
                || !GpPetController.isOwnedBy(entity, player.getUUID())) {
            // Không phải pet của mình (hoặc không phải pet) - KHÔNG tiêu thẻ
            player.sendSystemMessage(Component.literal("§cChỉ đổi tên được Pet CỦA CHÍNH BẠN."));
            return true;
        }
        if (BUSY.containsKey(player.getUUID())) {
            return true; // đang xử lý - chặn double-click
        }
        BUSY.put(player.getUUID(), Boolean.TRUE);
        try {
            Pet activePet = GpOwnership.activePet(player.getUUID());
            if (activePet == null || !GpOwnership.isEquippedPet(activePet)) {
                player.sendSystemMessage(Component.literal(
                        "§cBạn chưa triệu hồi Pet (hoặc chưa trang bị) - thẻ chưa bị tiêu."));
                return true;
            }
            // Ghi DB TRƯỚC theo UUID pet - thất bại thì KHÔNG tiêu thẻ
            boolean saved = RankQuestAPI.pets().updatePetAttributes(player.getUUID(),
                    activePet.petId(), java.util.Map.of(GpPetRoller.KEY_CUSTOM_NAME, typed));
            if (!saved) {
                player.sendSystemMessage(Component.literal(
                        "§cKhông lưu được tên - thẻ chưa bị tiêu. Thử lại sau."));
                return true;
            }
            // Thành công -> tiêu 1 thẻ + cập nhật entity NGAY
            entity.setCustomName(Component.literal(typed
                    + " §7(của §f" + player.getName().getString() + "§7)"));
            stack.shrink(1);
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.PLAYER_LEVELUP, SoundSource.MASTER, 0.7f, 1.4f);
            player.sendSystemMessage(Component.literal(
                    "§a✔ Đã đổi tên Pet thành " + typed + "§a! (tiêu 1 thẻ)"));
            LOGGER.info("[GachaPet] doi ten pet {} -> '{}' ({})",
                    activePet.petId(), typed, player.getName().getString());
            return true;
        } finally {
            BUSY.remove(player.getUUID());
        }
    }

    // ================= Tiện ích =================

    /**
     * Làm sạch tên: &-mã màu -> §, hex &#RRGGBB -> §x form, giới hạn 32 ký tự nhìn thấy.
     *
     * @return null nếu tên rỗng/chỉ khoảng trắng/quá dài
     */
    static String sanitizeName(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') {
                // &#RRGGBB -> §x§R§R§G§G§B§B
                if (i + 7 < s.length() && s.charAt(i + 1) == '#'
                        && isHex(s.charAt(i + 2)) && isHex(s.charAt(i + 3))
                        && isHex(s.charAt(i + 4)) && isHex(s.charAt(i + 5))
                        && isHex(s.charAt(i + 6)) && isHex(s.charAt(i + 7))) {
                    sb.append('§').append('x');
                    for (int j = 2; j <= 7; j++) {
                        sb.append('§').append(Character.toLowerCase(s.charAt(i + j)));
                    }
                    i += 7;
                    continue;
                }
                // &X -> §X (mã màu/định dạng vanilla)
                char next = i + 1 < s.length() ? Character.toLowerCase(s.charAt(i + 1)) : '?';
                if ("0123456789abcdefklmnor".indexOf(next) >= 0) {
                    sb.append('§').append(next);
                    i++;
                    continue;
                }
                sb.append(c); // & thường -> giữ nguyên
                continue;
            }
            if (c == '§') {
                // người chơi gõ thẳng § - chấp nhận nếu có code theo sau, bỏ nếu lở lửng
                if (i + 1 < s.length()) {
                    sb.append(c).append(s.charAt(i + 1));
                    i++;
                }
                continue;
            }
            sb.append(c);
        }
        String out = sb.toString();
        if (visibleLength(out) == 0 || visibleLength(out) > 32) {
            return null;
        }
        return out;
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static int visibleLength(String text) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '§' && i + 1 < text.length()) {
                i++;
                continue;
            }
            n++;
        }
        return n;
    }

    /** Test/chẩn đoán: số player đang chờ nhập tên. */
    public static int pendingCount() {
        return PENDING.size();
    }

    /** Tự-cứu: xoá pending của CHÍNH người chơi (/rq clearchat); true nếu trước đó đang kẹt. */
    public static boolean clearPendingOf(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        return PENDING.remove(playerId) != null;
    }

    /** v3.1 TỰ CHỮA: xoá pending khi player thoát (không ai kẹt trạng thái nuốt chat). */
    public static void clearPending(UUID playerId) {
        if (playerId != null) {
            PENDING.remove(playerId);
        }
    }
}
