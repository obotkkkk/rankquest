package com.rankquest.economyshop;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Migration dữ liệu giá shop:
 * <ul>
 *   <li>Gộp 10 vật phẩm của {@code shop/sell.json} mặc định cũ vào
 *       {@code economyshop/shop.json} (chỉ đọc file cũ một lần khi migration).</li>
 *   <li>Giá mua {@code buy} giữ nguyên; giá bán {@code sell} được tính lại theo
 *       công thức {@code round(BUY_PRICE * 0.967)} và luôn nhỏ hơn {@code buy}.</li>
 *   <li>Không đổi field/metadata khác; backup file trước khi ghi; chạy lại là
 *       idempotent (cùng buy -> cùng sell, không nhân đôi vật phẩm).</li>
 * </ul>
 */
public final class ShopPriceMigration {
    /** Tỉ lệ quy đổi giá bán mới: SELL_PRICE = BUY_PRICE * 0.967. */
    public static final BigDecimal SELL_RATIO = new BigDecimal("0.967");
    public static final String BACKUP_SUFFIX = ".bak-v1.8.6";
    public static final String MARKER_FILE = ".pricing-v2";
    public static final String LEGACY_SELL_RELATIVE = "shop/sell.json";

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    private ShopPriceMigration() {
    }

    public record Result(boolean changed, int updatedSellPrices, int addedLegacyItems,
                         int totalItems, int categories, Path backup, boolean backupCreated) {
    }

    private record LegacyData(Set<String> itemIds,
                              Map<String, BigDecimal> buyPrices,
                              Map<String, List<String>> categories) {
        static final LegacyData EMPTY = new LegacyData(Set.of(), Map.of(), Map.of());
    }

    /**
     * Tính giá bán mục tiêu theo tỷ lệ 0.967 (làm tròn HALF_UP về số nguyên Point),
     * và bảo đảm luôn nhỏ hơn giá mua. Trả về null nếu không thể có giá bán hợp lệ.
     */
    public static BigDecimal targetSell(BigDecimal buyPrice) {
        if (buyPrice == null || buyPrice.signum() <= 0) {
            return null;
        }
        BigDecimal target = buyPrice.multiply(SELL_RATIO)
                .setScale(0, RoundingMode.HALF_UP);
        BigDecimal maxSell = buyPrice.subtract(BigDecimal.ONE)
                .setScale(0, RoundingMode.FLOOR);
        if (maxSell.signum() <= 0) {
            return null;
        }
        if (target.compareTo(maxSell) > 0) {
            target = maxSell;
        }
        if (target.signum() <= 0) {
            return null;
        }
        return target.stripTrailingZeros();
    }

    /** Đọc dữ liệu 10 vật phẩm cũ (items + buy + categories) từ sell.json legacy. */
    static LegacyData readLegacyData(Path legacySellFile) throws IOException {
        if (legacySellFile == null || Files.notExists(legacySellFile)) {
            return LegacyData.EMPTY;
        }
        JsonElement parsed = JsonParser.parseString(
                Files.readString(legacySellFile, StandardCharsets.UTF_8));
        if (!parsed.isJsonObject()) {
            return LegacyData.EMPTY;
        }
        JsonObject root = parsed.getAsJsonObject();
        Set<String> ids = new LinkedHashSet<>();
        Map<String, BigDecimal> buys = new LinkedHashMap<>();
        Map<String, List<String>> categories = new LinkedHashMap<>();

        JsonElement itemsEl = root.get("items");
        if (itemsEl == null) {
            itemsEl = root.get("prices");
        }
        if (itemsEl != null && itemsEl.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : itemsEl.getAsJsonObject().entrySet()) {
                String id = normalizeId(entry.getKey());
                if (id != null) {
                    ids.add(id);
                }
            }
        }

        JsonElement buyEl = root.get("buy");
        if (buyEl != null && buyEl.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : buyEl.getAsJsonObject().entrySet()) {
                String id = normalizeId(entry.getKey());
                if (id == null || !entry.getValue().isJsonPrimitive()) {
                    continue;
                }
                try {
                    BigDecimal value = new BigDecimal(entry.getValue().getAsString().trim());
                    if (value.signum() > 0) {
                        buys.put(id, value.stripTrailingZeros());
                    }
                } catch (RuntimeException ignored) {
                    // Bỏ qua giá legacy không hợp lệ; file shop.json hiện tại vẫn là nguồn chính.
                }
            }
        }

        JsonElement catsEl = root.get("categories");
        if (catsEl != null && catsEl.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : catsEl.getAsJsonObject().entrySet()) {
                if (!entry.getValue().isJsonArray()) {
                    continue;
                }
                List<String> categoryIds = new ArrayList<>();
                for (JsonElement idEl : entry.getValue().getAsJsonArray()) {
                    if (!idEl.isJsonPrimitive()) {
                        continue;
                    }
                    String id = normalizeId(idEl.getAsString());
                    if (id != null) {
                        categoryIds.add(id);
                    }
                }
                categories.put(entry.getKey(), List.copyOf(categoryIds));
            }
        }
        return new LegacyData(Set.copyOf(ids), Map.copyOf(buys), Map.copyOf(categories));
    }

    /**
     * Migration một file shop.json. Backup được tạo trước khi ghi nếu có thay đổi.
     * Nếu marker đã tồn tại thì không chạy lại (tránh ghi đè chỉnh sửa admin sau này).
     */
    public static Result migrateFiles(Path shopFile, Path legacySellFile,
                                      Path backupFile, Path markerFile) throws IOException {
        JsonElement parsed = JsonParser.parseString(
                Files.readString(shopFile, StandardCharsets.UTF_8));
        if (!parsed.isJsonObject()) {
            throw new IllegalArgumentException("shop.json phải là JSON object");
        }
        JsonObject root = parsed.getAsJsonObject();
        if (markerFile != null && Files.exists(markerFile)) {
            int[] counts = countItems(root);
            return new Result(false, 0, 0, counts[0], counts[1], null, false);
        }

        LegacyData legacy = readLegacyData(legacySellFile);
        int[] changes = migrateJson(root, legacy);
        boolean changed = changes[0] > 0 || changes[1] > 0;
        Path usedBackup = null;
        boolean backupCreated = false;
        if (changed) {
            if (backupFile != null) {
                if (Files.notExists(backupFile)) {
                    Files.copy(shopFile, backupFile, StandardCopyOption.COPY_ATTRIBUTES);
                    backupCreated = true;
                }
                usedBackup = backupFile;
            }
            writeAtomically(shopFile, GSON.toJson(root) + "\n");
        }
        if (markerFile != null) {
            Path parent = markerFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(markerFile, "2\n", StandardCharsets.UTF_8);
        }
        int[] counts = countItems(root);
        return new Result(changed, changes[0], changes[1], counts[0], counts[1],
                usedBackup, backupCreated);
    }

    /** Ghi marker để lần load sau không tự động sửa lại file admin. */
    public static void writeMarker(Path markerFile) throws IOException {
        if (markerFile == null) {
            return;
        }
        Path parent = markerFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(markerFile, "2\n", StandardCharsets.UTF_8);
    }

    /**
     * Sửa trực tiếp cây JSON: trả về {@code [updatedSellPrices, addedLegacyItems]}.
     * Không thay đổi field nào ngoài {@code sell} của các item mua được, giữ nguyên
     * toàn bộ metadata/category/item khác.
     */
    static int[] migrateJson(JsonObject root, LegacyData legacy) {
        if (!root.has("categories") || !root.get("categories").isJsonArray()) {
            throw new IllegalArgumentException("shop.json thiếu mảng categories");
        }
        JsonArray categories = root.getAsJsonArray("categories");
        Map<String, JsonObject> existingItemsById = new LinkedHashMap<>();
        int updated = 0;

        for (JsonElement catEl : categories) {
            if (!catEl.isJsonObject()) continue;
            JsonObject category = catEl.getAsJsonObject();
            JsonElement itemsEl = category.get("items");
            if (itemsEl == null || !itemsEl.isJsonArray()) continue;
            for (JsonElement itemEl : itemsEl.getAsJsonArray()) {
                if (!itemEl.isJsonObject()) continue;
                JsonObject item = itemEl.getAsJsonObject();
                if (!item.has("item") || !item.get("item").isJsonPrimitive()) continue;
                String itemId = normalizeId(item.get("item").getAsString());
                if (itemId == null) continue;
                existingItemsById.putIfAbsent(itemId, item);

                BigDecimal buy = readPositiveDecimal(item.get("buy"));
                if (buy == null) {
                    continue; // item chỉ bán (không có buy) giữ nguyên
                }
                boolean legacySell = legacy.itemIds().contains(itemId);
                boolean hasSellField = item.has("sell") && item.get("sell") != null
                        && !item.get("sell").isJsonNull();
                if (!hasSellField && !legacySell) {
                    continue; // giữ nguyên item mua-only (sách phù phép...)
                }
                BigDecimal target = targetSell(buy);
                if (target == null) {
                    continue;
                }
                BigDecimal current = readPositiveDecimal(item.get("sell"));
                if (!hasSellField || current == null || current.compareTo(target) != 0) {
                    item.addProperty("sell", target.toPlainString());
                    updated++;
                }
            }
        }

        // Gộp các vật phẩm legacy còn thiếu (ví dụ netherite_ingot ở bản v1.8.6).
        int added = 0;
        for (String legacyId : legacy.itemIds()) {
            if (existingItemsById.containsKey(legacyId)) {
                continue;
            }
            BigDecimal legacyBuy = legacy.buyPrices().get(legacyId);
            if (legacyBuy == null || legacyBuy.signum() <= 0) {
                continue; // không có giá mua thì không thể tạo item hợp lệ
            }
            BigDecimal sell = targetSell(legacyBuy);
            if (sell == null) {
                continue;
            }
            JsonObject targetCategory = findBestCategoryForLegacy(categories, legacy, legacyId);
            if (targetCategory == null || !targetCategory.has("items")
                    || !targetCategory.get("items").isJsonArray()) {
                continue;
            }
            JsonObject newItem = new JsonObject();
            newItem.addProperty("item", legacyId);
            newItem.addProperty("buy", legacyBuy.toPlainString());
            newItem.addProperty("sell", sell.toPlainString());
            targetCategory.getAsJsonArray("items").add(newItem);
            existingItemsById.put(legacyId, newItem);
            added++;
        }
        return new int[]{updated, added};
    }

    private static JsonObject findBestCategoryForLegacy(JsonArray categories, LegacyData legacy,
                                                        String missingId) {
        Map<String, Integer> totals = new LinkedHashMap<>();
        for (JsonElement catEl : categories) {
            if (!catEl.isJsonObject()) continue;
            JsonObject cat = catEl.getAsJsonObject();
            if (!cat.has("id") || !cat.get("id").isJsonPrimitive()) continue;
            int total = 0;
            JsonElement itemsEl = cat.get("items");
            if (itemsEl != null && itemsEl.isJsonArray()) {
                for (JsonElement itemEl : itemsEl.getAsJsonArray()) {
                    if (!itemEl.isJsonObject()) continue;
                    JsonObject item = itemEl.getAsJsonObject();
                    if (item.has("item") && item.get("item").isJsonPrimitive()) {
                        String id = normalizeId(item.get("item").getAsString());
                        if (id != null && legacy.itemIds().contains(id)) {
                            total++;
                        }
                    }
                }
            }
            totals.put(cat.get("id").getAsString(), total);
        }
        // 1) Danh mục legacy chứa item này: chọn danh mục hiện tại có nhiều item legacy trùng nhất.
        for (List<String> ids : legacy.categories().values()) {
            if (!ids.contains(missingId)) continue;
            String bestCat = null;
            int bestScore = -1;
            for (Map.Entry<String, Integer> entry : totals.entrySet()) {
                JsonObject cat = findCategory(categories, entry.getKey());
                int score = overlapScore(cat, ids);
                if (score > bestScore) {
                    bestScore = score;
                    bestCat = entry.getKey();
                }
            }
            if (bestCat != null && bestScore > 0) {
                return findCategory(categories, bestCat);
            }
        }
        // 2) Fallback: danh mục đang chứa nhiều item legacy nhất.
        String bestCat = null;
        int bestTotal = -1;
        for (Map.Entry<String, Integer> entry : totals.entrySet()) {
            if (entry.getValue() > bestTotal) {
                bestTotal = entry.getValue();
                bestCat = entry.getKey();
            }
        }
        if (bestCat != null && bestTotal > 0) {
            return findCategory(categories, bestCat);
        }
        // 3) Fallback cuối: ưu tiên "minerals", nếu không có thì danh mục đầu tiên.
        JsonObject minerals = findCategory(categories, "minerals");
        if (minerals != null) return minerals;
        for (JsonElement catEl : categories) {
            if (catEl.isJsonObject()) return catEl.getAsJsonObject();
        }
        return null;
    }

    private static int overlapScore(JsonObject category, List<String> legacyIds) {
        if (category == null) return 0;
        JsonElement itemsEl = category.get("items");
        if (itemsEl == null || !itemsEl.isJsonArray()) return 0;
        Set<String> present = new LinkedHashSet<>();
        for (JsonElement itemEl : itemsEl.getAsJsonArray()) {
            if (!itemEl.isJsonObject()) continue;
            JsonObject item = itemEl.getAsJsonObject();
            if (item.has("item") && item.get("item").isJsonPrimitive()) {
                String id = normalizeId(item.get("item").getAsString());
                if (id != null) present.add(id);
            }
        }
        int score = 0;
        for (String id : legacyIds) {
            if (present.contains(id)) score++;
        }
        return score;
    }

    private static JsonObject findCategory(JsonArray categories, String id) {
        for (JsonElement catEl : categories) {
            if (!catEl.isJsonObject()) continue;
            JsonObject cat = catEl.getAsJsonObject();
            if (cat.has("id") && cat.get("id").isJsonPrimitive()
                    && id.equals(cat.get("id").getAsString())) {
                return cat;
            }
        }
        return null;
    }

    private static int[] countItems(JsonObject root) {
        int total = 0;
        int cats = 0;
        if (root.has("categories") && root.get("categories").isJsonArray()) {
            for (JsonElement catEl : root.getAsJsonArray("categories")) {
                if (!catEl.isJsonObject()) continue;
                cats++;
                JsonElement itemsEl = catEl.getAsJsonObject().get("items");
                if (itemsEl != null && itemsEl.isJsonArray()) {
                    for (JsonElement itemEl : itemsEl.getAsJsonArray()) {
                        if (itemEl.isJsonObject()) total++;
                    }
                }
            }
        }
        return new int[]{total, cats};
    }

    private static BigDecimal readPositiveDecimal(JsonElement el) {
        if (el == null || !el.isJsonPrimitive()) return null;
        try {
            BigDecimal value = new BigDecimal(el.getAsString().trim());
            return value.signum() > 0 ? value : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String normalizeId(String raw) {
        if (raw == null) return null;
        String id = raw.trim().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_.-]+:[a-z0-9/_.-]+")) {
            return null;
        }
        return id;
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
