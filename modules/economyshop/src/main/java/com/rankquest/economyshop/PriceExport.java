package com.rankquest.economyshop;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Xuất danh sách giá shop ra JSON để mod CLIENT (Price Viewer) đọc và hiển thị giá
 * ngay trên tooltip vật phẩm.
 *
 * <p>File: {@code config/rankquest/economyshop/prices-export.json} — admin copy file này
 * vào thư mục {@code config/rankquest/} của client (hoặc để cùng đường dẫn trong instance
 * client) là mod hiện giá. Chạy lại (reload) sẽ cập nhật file.</p>
 */
public final class PriceExport {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public record ItemEntry(String id, long buy, long sell, boolean buyEnabled, boolean sellEnabled) {
    }

    public static class Export {
        public int version = 1;
        public long updatedAt = System.currentTimeMillis();
        public List<ItemEntry> items = new ArrayList<>();
    }

    private PriceExport() {
    }

    /** Ghi file xuất giá (gọi lúc SERVER_STARTED và sau reload config shop). */
    public static void write() {
        try {
            Export ex = new Export();
            for (ShopItemDef def : EconomyShop.config().allItems()) {
                long buy = def.buyEnabled() ? norm(def.buyPrice()) : 0;
                long sell = def.sellEnabled() ? norm(def.sellPrice()) : 0;
                if (buy <= 0 && sell <= 0) {
                    continue;
                }
                ex.items.add(new ItemEntry(def.itemId(), buy, sell,
                        def.buyEnabled(), def.sellEnabled()));
            }
            Path dir = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("rankquest");
            Files.createDirectories(dir.resolve("economyshop"));
            Path out = dir.resolve("economyshop").resolve("prices-export.json");
            Files.writeString(out, GSON.toJson(ex), StandardCharsets.UTF_8);
            LOGGER.info("[PriceExport] xuất {} giá -> {}", ex.items.size(), out);
        } catch (Exception e) {
            LOGGER.error("[PriceExport] xuất giá lỗi: {}", e.toString());
        }
    }

    private static long norm(BigDecimal v) {
        if (v == null || v.signum() <= 0) {
            return 0;
        }
        return v.setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }
}
