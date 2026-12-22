package com.rankquest.priceviewer;

import com.google.gson.Gson;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CLIENT-ONLY mod: hiện giá mua/bán của shop ngay trên tooltip vật phẩm.
 *
 * <p>Nguồn giá: file {@code config/rankquest/economyshop/prices-export.json} — server
 * xuất tự động (module economyshop); copy file đó vào cùng đường dẫn trong thư mục
 * .minecraft của client. Lệnh {@code /priceviewer reload} nạp lại không cần restart game.</p>
 *
 * <p>Không phụ thuộc server: chỉ đọc file local — tách biệt hoàn toàn với mod server.</p>
 */
public final class PriceViewerClient implements ClientModInitializer {

    /** Payload nhận từ server: bảng giá JSON NÉN GZIP (byte array - tránh giới hạn 32767). */
    public record PricesPayload(byte[] gz)
            implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
        public static final net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<PricesPayload> TYPE =
                new net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<>(
                        net.minecraft.resources.Identifier.parse("rankquest:prices"));
        public static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, PricesPayload> CODEC =
                new net.minecraft.network.codec.StreamCodec<>() {
            @Override
            public PricesPayload decode(net.minecraft.network.RegistryFriendlyByteBuf buf) {
                int n = buf.readVarInt();
                byte[] d = new byte[n];
                buf.readBytes(d);
                return new PricesPayload(d);
            }

            @Override
            public void encode(net.minecraft.network.RegistryFriendlyByteBuf buf, PricesPayload p) {
                buf.writeVarInt(p.gz().length);
                buf.writeBytes(p.gz());
            }
        };

        @Override
        public net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<? extends
                net.minecraft.network.protocol.common.custom.CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static final Logger LOGGER = LoggerFactory.getLogger("PriceViewer");
    private static final Gson GSON = new Gson();
    private static final Map<Item, Entry> PRICES = new HashMap<>();
    private static volatile long loadedAt = 0;

    public static final class Entry {
        long buy;
        long sell;
    }

    public static final class Export {
        int version;
        long updatedAt;
        List<ItemEntry> items;
    }

    public record ItemEntry(String id, long buy, long sell, boolean buyEnabled, boolean sellEnabled) {
    }

    @Override
    public void onInitializeClient() {
        reload();
        // Đăng ký payload type TRƯỚC (bắt buộc từ Fabric 26.x - không đăng ký thì crash
        // "no payload type has been registered")
        net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay()
                .register(PricesPayload.TYPE, PricesPayload.CODEC);
        // Nhận bảng giá từ server MỖI LẦN vào server (đổi địa chỉ server = server mới
        // tự gửi bảng giá của nó) - không cần copy file tay.
        ClientPlayNetworking.registerGlobalReceiver(PricesPayload.TYPE, (payload, context) -> {
            try {
                var bos = new java.io.ByteArrayOutputStream();
                try (var gis = new java.util.zip.GZIPInputStream(
                        new java.io.ByteArrayInputStream(payload.gz()))) {
                    gis.transferTo(bos);
                }
                String json = bos.toString(java.nio.charset.StandardCharsets.UTF_8);
                int n = applyJson(json);
                context.client().execute(() -> {
                    LOGGER.info("[PriceViewer] nhận bảng giá từ server: {} item ({} byte gzip)",
                            n, payload.gz().length);
                });
            } catch (RuntimeException | java.io.IOException e) {
                LOGGER.warn("[PriceViewer] payload giá lỗi: {}", e.toString());
            }
        });
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipType, lines) -> {
            if (stack.isEmpty() || PRICES.isEmpty()) {
                return;
            }
            Entry e = PRICES.get(stack.getItem());
            if (e == null) {
                return;
            }
            lines.add(Component.empty());
            if (e.buy > 0 && e.sell > 0) {
                lines.add(Component.literal("Mua: " + e.buy + " Point").withStyle(ChatFormatting.GOLD)
                        .append(Component.literal("  |  ").withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.literal("Bán: " + e.sell + " Point").withStyle(ChatFormatting.GREEN)));
            } else if (e.buy > 0) {
                lines.add(Component.literal("Mua: " + e.buy + " Point").withStyle(ChatFormatting.GOLD));
            } else if (e.sell > 0) {
                lines.add(Component.literal("Bán: " + e.sell + " Point").withStyle(ChatFormatting.GREEN));
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("priceviewer")
                        .then(ClientCommands.literal("reload").executes(ctx -> {
                            int n = reload();
                            ctx.getSource().sendFeedback(Component.literal(
                                    "§a[PriceViewer] Đã nạp " + n + " giá từ prices-export.json"));
                            return 1;
                        }))));
        LOGGER.info("[PriceViewer] khởi động xong ({} giá)", PRICES.size());
    }

    /** Áp JSON bảng giá nhận từ server + lưu lại file local (phòng offline). */
    public static int applyJson(String json) {
        if (json == null || json.isBlank()) {
            return 0;
        }
        try {
            Path file = FabricLoader.getInstance().getConfigDir()
                    .resolve("rankquest").resolve("economyshop").resolve("prices-export.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, json, StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("[PriceViewer] lưu file giá nhận được lỗi: {}", e.toString());
        }
        return reload();
    }

    /** Nạp (lại) file giá; trả về số item có giá. */
    public static int reload() {
        try {
            Path file = FabricLoader.getInstance().getConfigDir()
                    .resolve("rankquest").resolve("economyshop").resolve("prices-export.json");
            if (Files.notExists(file)) {
                LOGGER.warn("[PriceViewer] chưa có {} - copy từ server để hiện giá", file);
                PRICES.clear();
                return 0;
            }
            Export ex = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Export.class);
            Map<Item, Entry> out = new HashMap<>();
            if (ex != null && ex.items != null) {
                for (ItemEntry it : ex.items) {
                    var itemOpt = BuiltInRegistries.ITEM.get(Identifier.parse(it.id()));
                    if (itemOpt.isEmpty() || (it.buy() <= 0 && it.sell() <= 0)) {
                        continue;
                    }
                    Item item = itemOpt.orElseThrow().value();
                    Entry e = new Entry();
                    e.buy = it.buy();
                    e.sell = it.sell();
                    out.put(item, e);
                }
            }
            PRICES.clear();
            PRICES.putAll(out);
            loadedAt = System.currentTimeMillis();
            LOGGER.info("[PriceViewer] nạp {} giá từ {}", PRICES.size(), file);
            return PRICES.size();
        } catch (Exception e) {
            LOGGER.error("[PriceViewer] nạp giá lỗi: {}", e.toString());
            return PRICES.size();
        }
    }

    public static long loadedAt() {
        return loadedAt;
    }
}
