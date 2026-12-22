package com.rankquest.economyshop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Cấu hình shop mặc định: {@code <configDir>/economyshop/shop.json}.
 *
 * <p>Quy tắc:</p>
 * <ul>
 *   <li>Nếu file chưa có thì chép resource mặc định ra file (chỉ 1 lần).</li>
 *   <li>Không bao giờ ghi đè file đang có của admin.</li>
 *   <li>File lỗi: log rõ ràng và giữ bản hợp lệ gần nhất; nếu chưa từng có bản
 *       hợp lệ thì dùng dữ liệu mặc định trong bộ nhớ.</li>
 *   <li>Kiểm tra ID vật phẩm/thuốc/phù phép, trùng lặp item + component, giá
 *       &gt; 0 và {@code sell < buy}.</li>
 * </ul>
 */
public final class EconomyShopConfig {
    public static final int SCHEMA_VERSION = 1;
    public static final String RESOURCE = "/rankquest/economyshop/shop.json";
    public static final String DIR_NAME = "economyshop";
    public static final String FILE_NAME = "shop.json";

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private static final Set<String> FORBIDDEN_ITEMS = Set.of(
            "minecraft:air", "minecraft:bedrock", "minecraft:spawner", "minecraft:trial_spawner",
            "minecraft:command_block", "minecraft:chain_command_block", "minecraft:repeating_command_block",
            "minecraft:command_block_minecart", "minecraft:barrier", "minecraft:structure_block",
            "minecraft:structure_void", "minecraft:jigsaw", "minecraft:light", "minecraft:debug_stick",
            "minecraft:knowledge_book");

    private static final java.util.regex.Pattern CATEGORY_ID = java.util.regex.Pattern.compile("[a-z0-9_-]{1,40}");
    private static final java.util.regex.Pattern ID_PATTERN =
            java.util.regex.Pattern.compile("[a-z0-9_.-]+:[a-z0-9/_.-]+");

    private record Snapshot(List<ShopCategoryDef> categories,
                            Map<String, ShopCategoryDef> categoriesById,
                            Map<String, ShopItemDef> itemsByKey,
                            Map<String, BigDecimal> sellPriceByItemId) {
        static final Snapshot EMPTY = new Snapshot(List.of(), Map.of(), Map.of(), Map.of());
    }

    private final Path configDir;
    private final Path file;
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    public EconomyShopConfig(Path configDir) {
        this.configDir = configDir;
        this.file = configDir.resolve(DIR_NAME).resolve(FILE_NAME);
        if (!reload()) {
            Snapshot fallback = loadBundledSnapshot();
            if (fallback != null) {
                snapshot = fallback;
            }
        }
    }

    private EconomyShopConfig(Path file, boolean bypass) {
        this.configDir = file == null ? null : file.getParent();
        this.file = file;
    }

    public Path file() {
        return file;
    }

    /** Tạo config từ JSON trong bộ nhớ (dùng cho test), ném lỗi nếu dữ liệu sai. */
    public static EconomyShopConfig fromJson(String json) {
        EconomyShopConfig config = new EconomyShopConfig(null, true);
        config.snapshot = parse(json);
        return config;
    }

    /** Đọc dữ liệu mặc định đóng gói trong jar. */
    public static EconomyShopConfig bundled() {
        EconomyShopConfig config = new EconomyShopConfig(null, true);
        Snapshot s = loadBundledSnapshot();
        if (s == null) {
            throw new IllegalStateException("Thiếu resource mặc định " + RESOURCE);
        }
        config.snapshot = s;
        return config;
    }

    /**
     * Nạp lại cấu hình. Trả về true nếu dữ liệu mới hợp lệ và đã được áp dụng;
     * false nếu lỗi (giữ nguyên bản hợp lệ trước đó).
     */
    public synchronized boolean reload() {
        if (file != null) {
            try {
                Files.createDirectories(file.getParent());
                if (Files.notExists(file)) {
                    copyBundledToFile();
                    // Bản bundled đã theo giá mới; đánh dấu để không tự sửa lại file admin sau này.
                    ShopPriceMigration.writeMarker(markerFile());
                    LOGGER.info("[RankQuest] Đã tạo cấu hình shop mặc định: {}", file);
                } else {
                    migrateLegacyPrices();
                }
                String json = Files.readString(file, StandardCharsets.UTF_8);
                Snapshot parsed = parse(json);
                snapshot = parsed;
                return true;
            } catch (Exception e) {
                if (snapshot == Snapshot.EMPTY) {
                    Snapshot fallback = loadBundledSnapshot();
                    if (fallback != null) {
                        snapshot = fallback;
                    }
                }
                LOGGER.error("[RankQuest] Lỗi cấu hình shop {}: {} — giữ bản hợp lệ trước đó.",
                        file, e.getMessage());
                return false;
            }
        }
        return false;
    }

    private Path legacySellFile() {
        if (configDir == null) {
            return null;
        }
        return configDir.resolve(ShopPriceMigration.LEGACY_SELL_RELATIVE);
    }

    private Path markerFile() {
        return file == null ? null : file.resolveSibling(ShopPriceMigration.MARKER_FILE);
    }

    private Path backupFile() {
        return file == null ? null : file.resolveSibling(file.getFileName() + ShopPriceMigration.BACKUP_SUFFIX);
    }

    private void migrateLegacyPrices() {
        if (file == null || Files.notExists(file)) {
            return;
        }
        try {
            ShopPriceMigration.Result result = ShopPriceMigration.migrateFiles(
                    file, legacySellFile(), backupFile(), markerFile());
            if (result.changed()) {
                LOGGER.info("[RankQuest] Đã migration giá {}: {} sell, +{} legacy item(s), backup={}",
                        file, result.updatedSellPrices(), result.addedLegacyItems(),
                        result.backup() == null ? "(không có)" : result.backup());
            }
        } catch (Exception e) {
            // File lỗi/không đọc được sẽ do parse() báo lỗi rõ ràng và giữ bản hợp lệ cũ.
            LOGGER.warn("[RankQuest] Không migration được giá {}: {}", file, e.getMessage());
        }
    }

    private void copyBundledToFile() throws IOException {
        try (InputStream in = EconomyShopConfig.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("Thiếu resource mặc định " + RESOURCE);
            }
            Files.write(file, in.readAllBytes());
        }
    }

    private static Snapshot loadBundledSnapshot() {
        try (InputStream in = EconomyShopConfig.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("Thiếu resource mặc định " + RESOURCE);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] Không đọc được cấu hình shop mặc định: {}", e.getMessage());
            return null;
        }
    }

    private static Snapshot parse(String json) {
        JsonElement rootElement = JsonParser.parseString(json);
        if (!rootElement.isJsonObject()) {
            throw new IllegalArgumentException("shop.json phải là JSON object");
        }
        JsonObject root = rootElement.getAsJsonObject();
        if (root.has("schemaVersion")) {
            int version;
            try {
                version = root.get("schemaVersion").getAsInt();
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("schemaVersion phải là số nguyên");
            }
            if (version != SCHEMA_VERSION) {
                throw new IllegalArgumentException("schemaVersion không hỗ trợ: " + version);
            }
        }
        JsonElement catsElement = root.get("categories");
        if (catsElement == null || !catsElement.isJsonArray()) {
            throw new IllegalArgumentException("Thiếu mảng categories");
        }

        List<ShopCategoryDef> categories = new ArrayList<>();
        Map<String, ShopCategoryDef> byId = new LinkedHashMap<>();
        Map<String, ShopItemDef> itemsByKey = new LinkedHashMap<>();
        Map<String, BigDecimal> sellByItemId = new LinkedHashMap<>();

        for (JsonElement catEl : catsElement.getAsJsonArray()) {
            if (!catEl.isJsonObject()) {
                throw new IllegalArgumentException("Danh mục phải là JSON object");
            }
            JsonObject catObj = catEl.getAsJsonObject();
            String id = requireString(catObj, "id").trim();
            if (!CATEGORY_ID.matcher(id).matches()) {
                throw new IllegalArgumentException("ID danh mục không hợp lệ: " + id);
            }
            if (byId.containsKey(id)) {
                throw new IllegalArgumentException("Trùng ID danh mục: " + id);
            }
            String name = requireString(catObj, "name").trim();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("Tên danh mục trống: " + id);
            }
            String icon = requireString(catObj, "icon").trim().toLowerCase(Locale.ROOT);
            validateItemId(icon, "icon danh mục " + id);

            JsonElement itemsEl = catObj.get("items");
            if (itemsEl == null || !itemsEl.isJsonArray()) {
                throw new IllegalArgumentException("Danh mục " + id + " thiếu mảng items");
            }
            List<ShopItemDef> items = new ArrayList<>();
            for (JsonElement itemEl : itemsEl.getAsJsonArray()) {
                if (!itemEl.isJsonObject()) {
                    throw new IllegalArgumentException("Vật phẩm trong danh mục " + id + " phải là object");
                }
                ShopItemDef def = parseItem(itemEl.getAsJsonObject(), id);
                if (itemsByKey.containsKey(def.key())) {
                    throw new IllegalArgumentException("Trùng vật phẩm (item + component): " + def.key());
                }
                itemsByKey.put(def.key(), def);
                items.add(def);
                if (def.sellEnabled() && !def.hasComponents()) {
                    sellByItemId.putIfAbsent(def.itemId(), def.sellPrice());
                }
            }
            ShopCategoryDef category = new ShopCategoryDef(id, name, icon, items);
            categories.add(category);
            byId.put(id, category);
        }
        if (categories.isEmpty()) {
            throw new IllegalArgumentException("shop.json không có danh mục nào");
        }
        return new Snapshot(List.copyOf(categories), Map.copyOf(byId),
                java.util.Collections.unmodifiableMap(itemsByKey),
                java.util.Collections.unmodifiableMap(sellByItemId));
    }

    private static ShopItemDef parseItem(JsonObject obj, String categoryId) {
        String itemId = requireString(obj, "item").trim().toLowerCase(Locale.ROOT);
        validateItemId(itemId, "vật phẩm trong danh mục " + categoryId);
        if (isForbidden(itemId)) {
            throw new IllegalArgumentException("Vật phẩm bị cấm bán trong shop: " + itemId);
        }

        Map<String, Integer> enchantments = new LinkedHashMap<>();
        if (obj.has("enchantments")) {
            if (!obj.get("enchantments").isJsonObject()) {
                throw new IllegalArgumentException("enchantments phải là object: " + itemId);
            }
            for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("enchantments").entrySet()) {
                String enchId = e.getKey().trim().toLowerCase(Locale.ROOT);
                validateEnchantment(enchId, e.getValue());
                enchantments.put(enchId, e.getValue().getAsInt());
            }
        }
        String potionId = null;
        if (obj.has("potion")) {
            potionId = obj.get("potion").getAsString().trim().toLowerCase(Locale.ROOT);
            validatePotionId(potionId);
        }

        BigDecimal buy = parsePrice(obj, "buy", itemId);
        BigDecimal sell = parsePrice(obj, "sell", itemId);
        if (buy == null && sell == null) {
            throw new IllegalArgumentException("Vật phẩm phải có ít nhất buy hoặc sell: " + itemId);
        }
        if (buy != null && sell != null && sell.compareTo(buy) >= 0) {
            throw new IllegalArgumentException("Giá bán phải nhỏ hơn giá mua cho " + itemId
                    + " (sell=" + sell + ", buy=" + buy + ")");
        }
        return new ShopItemDef(categoryId, itemId, enchantments, potionId,
                buy == null ? BigDecimal.ZERO : buy,
                sell == null ? BigDecimal.ZERO : sell);
    }

    private static BigDecimal parsePrice(JsonObject obj, String field, String itemId) {
        JsonElement el = obj.get(field);
        if (el == null || el.isJsonNull()) {
            return null;
        }
        if (!el.isJsonPrimitive()) {
            throw new IllegalArgumentException("Giá " + field + " phải là số thập phân: " + itemId);
        }
        BigDecimal value;
        try {
            value = new BigDecimal(el.getAsString().trim());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Giá " + field + " không hợp lệ cho " + itemId);
        }
        if (value.signum() <= 0) {
            throw new IllegalArgumentException("Giá " + field + " phải lớn hơn 0 cho " + itemId);
        }
        return value.stripTrailingZeros();
    }

    private static String requireString(JsonObject obj, String field) {
        JsonElement el = obj.get(field);
        if (el == null || !el.isJsonPrimitive()) {
            throw new IllegalArgumentException("Thiếu trường " + field);
        }
        return el.getAsString();
    }

    private static void validateItemId(String itemId, String context) {
        if (!ID_PATTERN.matcher(itemId).matches()) {
            throw new IllegalArgumentException("ID vật phẩm không hợp lệ (" + context + "): " + itemId);
        }
        Identifier loc = Identifier.tryParse(itemId);
        if (loc == null || BuiltInRegistries.ITEM.get(loc).isEmpty()) {
            throw new IllegalArgumentException("Vật phẩm không tồn tại trong 1.21.11 ("
                    + context + "): " + itemId);
        }
    }

    private static boolean isForbidden(String itemId) {
        return FORBIDDEN_ITEMS.contains(itemId) || itemId.endsWith("_spawn_egg");
    }

    private static void validatePotionId(String potionId) {
        if (!ID_PATTERN.matcher(potionId).matches()) {
            throw new IllegalArgumentException("ID thuốc không hợp lệ: " + potionId);
        }
        Identifier loc = Identifier.tryParse(potionId);
        if (loc == null || BuiltInRegistries.POTION.get(loc).isEmpty()) {
            throw new IllegalArgumentException("Loại thuốc không tồn tại: " + potionId);
        }
    }

    private static void validateEnchantment(String enchId, JsonElement levelEl) {
        if (!ID_PATTERN.matcher(enchId).matches()) {
            throw new IllegalArgumentException("ID phù phép không hợp lệ: " + enchId);
        }
        if (levelEl == null || !levelEl.isJsonPrimitive()) {
            throw new IllegalArgumentException("Cấp phù phép không hợp lệ: " + enchId);
        }
        int level;
        try {
            level = levelEl.getAsInt();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Cấp phù phép không phải số nguyên: " + enchId);
        }
        if (level <= 0) {
            throw new IllegalArgumentException("Cấp phù phép phải > 0: " + enchId);
        }
        Identifier loc = Identifier.tryParse(enchId);
        if (loc == null) {
            throw new IllegalArgumentException("ID phù phép không hợp lệ: " + enchId);
        }
        MinecraftServer server = RankQuestAPI.isReady() ? RankQuestAPI.server() : null;
        if (server != null) {
            var registry = server.registryAccess().lookup(Registries.ENCHANTMENT).orElse(null);
            if (registry != null && registry.get(loc).isEmpty()) {
                throw new IllegalArgumentException("Phù phép không tồn tại: " + enchId);
            }
        }
    }

    // ---------------- truy vấn ----------------

    public List<ShopCategoryDef> categories() {
        return snapshot.categories();
    }

    public ShopCategoryDef category(String id) {
        return id == null ? null : snapshot.categoriesById().get(id);
    }

    /** Danh sách item của shop (cho PriceExport). */
    public java.util.List<ShopItemDef> allItems() {
        return new java.util.ArrayList<>(snapshot.itemsByKey().values());
    }

    public ShopItemDef itemByKey(String key) {
        return key == null ? null : snapshot.itemsByKey().get(key);
    }

    public boolean isEmpty() {
        return snapshot.categories().isEmpty();
    }

    /**
     * Giá bán cho một ItemStack "sạch" (không custom name, không phù phép, không
     * component khác mặc định). Trả về null nếu không bán được.
     */
    public BigDecimal sellPriceForClean(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        BigDecimal price = snapshot.sellPriceByItemId().get(itemId);
        if (price == null || price.signum() <= 0) {
            return null;
        }
        ItemStack fresh = new ItemStack(stack.getItem());
        if (!ItemStack.isSameItemSameComponents(stack, fresh)) {
            return null;
        }
        return ShopPricing.sellPrice(itemId, price);
    }

    /** Giá bán cho vật phẩm bên trong Shulker Box (theo đúng luật "sạch"). */
    public BigDecimal sellPriceForShulkerContent(ItemStack stack) {
        return sellPriceForClean(stack);
    }

    /** Giá bán theo registry id (chỉ dành cho item thường, không component) - GIÁ ĐỘNG theo cung cầu. */
    public BigDecimal sellPriceForItemId(String itemId) {
        if (itemId == null) return null;
        BigDecimal price = snapshot.sellPriceByItemId().get(itemId.trim().toLowerCase(Locale.ROOT));
        if (price == null || price.signum() <= 0) {
            return null;
        }
        return ShopPricing.sellPrice(itemId, price);
    }
}
