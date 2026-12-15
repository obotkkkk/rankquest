package com.rankquest.shop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class SellConfig {
    public static final int SCHEMA_VERSION = 1;
    private static final String RESOURCE = "/rankquest/shop/sell.json";

    private final Map<String, BigDecimal> prices = new LinkedHashMap<>();
    private final Map<String, BigDecimal> buyPrices = new LinkedHashMap<>();
    private final Map<String, java.util.List<String>> categories = new LinkedHashMap<>();
    private final Path file;

    public SellConfig(Path configDir) {
        this.file = configDir.resolve("shop").resolve("sell.json");
        reload();
    }

    public SellConfig() {
        this.file = null;
        try (InputStream in = SellConfig.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("Missing sell.json resource");
            parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalArgumentException("Không đọc được cấu hình bán vật phẩm", e);
        }
    }

    public static SellConfig fromJson(String json) {
        SellConfig config = new SellConfig(true);
        config.parse(json);
        return config;
    }

    private SellConfig(boolean bypass) {
        this.file = null;
    }

    public Path file() {
        return file;
    }

    public synchronized void reload() {
        prices.clear();
        if (file != null) {
            try {
                Files.createDirectories(file.getParent());
                if (Files.notExists(file)) copyDefaults();
                parse(Files.readString(file, StandardCharsets.UTF_8));
                return;
            } catch (Exception e) {
                try {
                    copyDefaults();
                    parse(Files.readString(file, StandardCharsets.UTF_8));
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        throw new IllegalArgumentException("Không đọc được cấu hình shop/sell.json");
    }

    private void copyDefaults() throws IOException {
        try (InputStream in = SellConfig.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("Missing sell.json resource");
            Files.write(file, in.readAllBytes());
        }
    }

    private void parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) throw new IllegalArgumentException("sell.json phải là JSON object");
        JsonObject object = root.getAsJsonObject();
        JsonObject priceObject;
        if (object.has("items") && object.get("items").isJsonObject()) {
            priceObject = object.getAsJsonObject("items");
        } else if (object.has("prices") && object.get("prices").isJsonObject()) {
            priceObject = object.getAsJsonObject("prices");
        } else if (object.has("buy") && object.get("buy").isJsonObject()) {
            priceObject = new JsonObject();
        } else {
            priceObject = object;
        }
        Map<String, BigDecimal> validated = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : priceObject.entrySet()) {
            if ("schemaVersion".equals(entry.getKey()) || "version".equals(entry.getKey())) continue;
            if (!entry.getValue().isJsonPrimitive()) {
                throw new IllegalArgumentException("Giá của " + entry.getKey() + " phải là số thập phân");
            }
            String id = entry.getKey().trim().toLowerCase(Locale.ROOT);
            if (!id.matches("[a-z0-9_.-]+:[a-z0-9/_.-]+")) {
                throw new IllegalArgumentException("Registry id không hợp lệ: " + entry.getKey());
            }
            try {
                BigDecimal price = new BigDecimal(entry.getValue().getAsString().trim());
                if (price.signum() < 0) throw new NumberFormatException("âm");
                validated.put(id, price.stripTrailingZeros());
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Giá không hợp lệ cho " + entry.getKey());
            }
        }
        synchronized (this) {
            prices.clear();
            prices.putAll(validated);
        }
        Map<String, BigDecimal> validatedBuy = new LinkedHashMap<>();
        JsonObject buyObject = object.has("buy") && object.get("buy").isJsonObject()
                ? object.getAsJsonObject("buy")
                : null;
        if (buyObject != null) {
            for (Map.Entry<String, JsonElement> entry : buyObject.entrySet()) {
                String id = entry.getKey().trim().toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9_.-]+:[a-z0-9/_.-]+") || !entry.getValue().isJsonPrimitive()) {
                    throw new IllegalArgumentException("Mục mua không hợp lệ: " + entry.getKey());
                }
                try {
                    BigDecimal price = new BigDecimal(entry.getValue().getAsString().trim());
                    if (price.signum() < 0) throw new NumberFormatException("âm");
                    validatedBuy.put(id, price.stripTrailingZeros());
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("Giá mua không hợp lệ cho " + entry.getKey());
                }
            }
        }
        synchronized (this) {
            buyPrices.clear();
            buyPrices.putAll(validatedBuy);
        }
        Map<String, java.util.List<String>> validatedCategories = new LinkedHashMap<>();
        JsonObject categoryObject = object.has("categories") && object.get("categories").isJsonObject()
                ? object.getAsJsonObject("categories")
                : null;
        if (categoryObject != null) {
            for (Map.Entry<String, JsonElement> entry : categoryObject.entrySet()) {
                if (!entry.getValue().isJsonArray()) {
                    throw new IllegalArgumentException("Danh mục " + entry.getKey() + " phải là danh sách item");
                }
                java.util.List<String> ids = new java.util.ArrayList<>();
                for (JsonElement item : entry.getValue().getAsJsonArray()) {
                    if (!item.isJsonPrimitive()) continue;
                    String id = item.getAsString().trim().toLowerCase(Locale.ROOT);
                    if (id.matches("[a-z0-9_.-]+:[a-z0-9/_.-]+")) {
                        ids.add(id);
                    }
                }
                validatedCategories.put(entry.getKey().trim(), java.util.List.copyOf(ids));
            }
        }
        if (validatedCategories.isEmpty()) {
            validatedCategories.put("Khối xây dựng", java.util.List.of(
                    "minecraft:cobblestone", "minecraft:oak_log"));
            validatedCategories.put("Khoáng sản", java.util.List.of(
                    "minecraft:coal", "minecraft:copper_ingot", "minecraft:iron_ingot",
                    "minecraft:gold_ingot", "minecraft:diamond", "minecraft:emerald",
                    "minecraft:netherite_ingot"));
            validatedCategories.put("Nông phẩm", java.util.List.of("minecraft:wheat"));
        }
        synchronized (this) {
            categories.clear();
            categories.putAll(validatedCategories);
        }
    }

    public synchronized BigDecimal priceFor(String registryId) {
        if (registryId == null) return null;
        return prices.get(registryId.trim().toLowerCase(Locale.ROOT));
    }

    public synchronized int size() {
        return prices.size();
    }

    public synchronized BigDecimal buyPriceFor(String registryId) {
        if (registryId == null) return null;
        return buyPrices.get(registryId.trim().toLowerCase(Locale.ROOT));
    }

    public synchronized java.util.Map<String, BigDecimal> buyPrices() {
        return java.util.Map.copyOf(buyPrices);
    }

    public synchronized java.util.Map<String, java.util.List<String>> categories() {
        return java.util.Map.copyOf(categories);
    }
}
