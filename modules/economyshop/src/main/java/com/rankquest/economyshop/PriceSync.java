package com.rankquest.economyshop;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

/**
 * API giá cho CLIENT (yêu cầu: client vào server lấy được giá; đổi địa chỉ server
 * (vào server khác trong network) thì server MỚI tự gửi lại bảng giá mới).
 *
 * <p>Kênh: {@code rankquest:prices} — server gửi JSON bảng giá (giống prices-export.json)
 * NGAY khi player kết nối vào server. Client có mod PriceViewer sẽ nhận và hiển thị;
 * client thường (không mod) bị server bỏ qua an toàn (channel không đăng ký).</p>
 */
public final class PriceSync {

    public static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Payload: bảng giá JSON NÉN GZIP (byte array - tránh giới hạn 32767 ký tự của chuỗi
     *  từng đá player khi join vì JSON 146KB). Giới hạn packet custom payload là 1MB. */
    public record PricesPayload(byte[] gz) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<PricesPayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.parse("rankquest:prices"));
        /** Codec tự viết: varint độ dài + byte thô - không đụng writeUtf/STRING_UTF8. */
        public static final StreamCodec<RegistryFriendlyByteBuf, PricesPayload> CODEC = new StreamCodec<>() {
            @Override
            public PricesPayload decode(RegistryFriendlyByteBuf buf) {
                int n = buf.readVarInt();
                byte[] d = new byte[n];
                buf.readBytes(d);
                return new PricesPayload(d);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buf, PricesPayload p) {
                buf.writeVarInt(p.gz().length);
                buf.writeBytes(p.gz());
            }
        };

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static volatile byte[] cachedGz = null;
    private static final Object LOCK = new Object();

    /** Nén 1 chuỗi JSON thành gzip byte array. */
    static byte[] gzip(String json) {
        try {
            var bos = new java.io.ByteArrayOutputStream();
            try (var gz = new java.util.zip.GZIPOutputStream(bos)) {
                gz.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return bos.toByteArray();
        } catch (java.io.IOException e) {
            return new byte[0];
        }
    }

    private PriceSync() {
    }

    /** Gọi lúc SERVER_STARTED: đăng ký gửi bảng giá khi player join. */
    public static void init() {
        // Đăng ký payload type clientbound (bắt buộc - không đăng ký thì send ném lỗi)
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C()
                .register(PricesPayload.TYPE, PricesPayload.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            try {
                send(handler.player);
            } catch (RuntimeException e) {
                LOGGER.warn("[PriceSync] gửi giá cho {} lỗi: {}",
                        handler.player.getName().getString(), e.toString());
            }
        });
        LOGGER.info("[PriceSync] sẵn sàng - gửi bảng giá qua kênh rankquest:prices khi player join");
    }

    /** Gửi bảng giá cho 1 player (lấy cache gzip; chưa có thì build từ PriceExport). */
    public static void send(net.minecraft.server.level.ServerPlayer player) {
        byte[] gz = currentGz();
        if (gz == null || gz.length == 0) {
            return;
        }
        try {
            ServerPlayNetworking.send(player, new PricesPayload(gz));
        } catch (RuntimeException e) {
            // client không có mod / channel không nhận được - bỏ qua an toàn
            LOGGER.debug("[PriceSync] không gửi được cho {}: {}", player.getName().getString(), e.toString());
        }
    }

    /** Gửi lại cho TOÀN BỘ người chơi đang online (sau reload config shop). */
    public static void broadcast(MinecraftServer server) {
        cachedGz = null; // ép build lại từ config mới
        byte[] gz = currentGz();
        if (gz == null || gz.length == 0 || server == null) {
            return;
        }
        for (var player : server.getPlayerList().getPlayers()) {
            send(player);
        }
    }

    private static byte[] currentGz() {
        byte[] gz = cachedGz;
        if (gz != null) {
            return gz;
        }
        synchronized (LOCK) {
            if (cachedGz == null) {
                String json = PriceExport.buildJson();
                cachedGz = json.isBlank() ? new byte[0] : gzip(json);
                LOGGER.info("[PriceSync] bảng giá: {} ký tự -> {} byte gzip", json.length(), cachedGz.length);
            }
            return cachedGz;
        }
    }

    /** Refreshe cache sau khi config shop reload. */
    public static void invalidate() {
        synchronized (LOCK) {
            cachedGz = null;
        }
    }
}
