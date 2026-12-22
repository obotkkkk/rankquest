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

    /** Payload 1 lần: toàn bộ bảng giá dạng JSON. */
    public record PricesPayload(String json) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<PricesPayload> TYPE =
                new CustomPacketPayload.Type<>(Identifier.parse("rankquest:prices"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PricesPayload> CODEC =
                StreamCodec.composite(ByteBufCodecs.STRING_UTF8, PricesPayload::json, PricesPayload::new);

        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static volatile String cachedJson = null;
    private static final Object LOCK = new Object();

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

    /** Gửi bảng giá cho 1 player (lấy cache; chưa có thì build từ PriceExport). */
    public static void send(net.minecraft.server.level.ServerPlayer player) {
        String json = currentJson();
        if (json == null || json.isEmpty()) {
            return;
        }
        try {
            ServerPlayNetworking.send(player, new PricesPayload(json));
        } catch (RuntimeException e) {
            // client không có mod / channel không nhận được - bỏ qua an toàn
            LOGGER.debug("[PriceSync] không gửi được cho {}: {}", player.getName().getString(), e.toString());
        }
    }

    /** Gửi lại cho TOÀN BỘ người chơi đang online (sau reload config shop). */
    public static void broadcast(MinecraftServer server) {
        cachedJson = null; // ép build lại từ config mới
        String json = currentJson();
        if (json == null || json.isEmpty() || server == null) {
            return;
        }
        for (var player : server.getPlayerList().getPlayers()) {
            send(player);
        }
    }

    private static String currentJson() {
        String json = cachedJson;
        if (json != null) {
            return json;
        }
        synchronized (LOCK) {
            if (cachedJson == null) {
                cachedJson = PriceExport.buildJson();
            }
            return cachedJson;
        }
    }

    /** Refreshe cache sau khi config shop reload. */
    public static void invalidate() {
        synchronized (LOCK) {
            cachedJson = null;
        }
    }
}
