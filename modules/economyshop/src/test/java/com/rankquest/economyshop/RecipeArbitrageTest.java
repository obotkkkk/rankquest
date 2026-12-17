package com.rankquest.economyshop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Duyệt toàn bộ recipe vanilla 1.21.11: với mọi sản phẩm có giá bán trong shop,
 * tổng giá bán không được cao hơn tổng giá mua nguyên liệu (kể cả nung và
 * chế khối ↔ thỏi).
 */
class RecipeArbitrageTest {

    private static Map<String, BigDecimal> buy;
    private static Map<String, BigDecimal> sell;
    private static Map<String, List<String>> tags;

    @BeforeAll
    static void bootstrapMinecraft() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        EconomyShopConfig config = EconomyShopConfig.bundled();
        buy = new HashMap<>();
        sell = new HashMap<>();
        for (ShopCategoryDef cat : config.categories()) {
            for (ShopItemDef item : cat.items()) {
                if (item.hasComponents()) continue;
                if (item.buyEnabled()) buy.putIfAbsent(item.itemId(), item.buyPrice());
                if (item.sellEnabled()) sell.putIfAbsent(item.itemId(), item.sellPrice());
            }
        }

        tags = new HashMap<>();
        try (ZipFile jar = new ZipFile(minecraftJar().toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("data/minecraft/tags/item/") || !name.endsWith(".json")) continue;
                String tag = "#" + name.substring("data/minecraft/tags/item/".length(), name.length() - 5);
                JsonObject obj = JsonParser.parseString(read(jar, entry)).getAsJsonObject();
                List<String> values = new ArrayList<>();
                if (obj.has("values") && obj.get("values").isJsonArray()) {
                    for (JsonElement v : obj.getAsJsonArray("values")) {
                        if (v.isJsonPrimitive()) values.add(v.getAsString());
                        else if (v.isJsonObject() && v.getAsJsonObject().has("id")) {
                            values.add(v.getAsJsonObject().get("id").getAsString());
                        }
                    }
                }
                tags.put(tag, values);
            }
        }
    }

    private static Path minecraftJar() throws Exception {
        URI uri = net.minecraft.SharedConstants.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        return Path.of(uri);
    }

    private static String read(ZipFile jar, ZipEntry entry) throws Exception {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void noCraftSmeltOrBlockConversionCanBeBoughtAndSoldForProfit() throws Exception {
        List<String> failures = new ArrayList<>();
        int checked = 0;
        try (ZipFile jar = new ZipFile(minecraftJar().toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("data/minecraft/recipe/") || !name.endsWith(".json")) continue;
                if (name.substring("data/minecraft/recipe/".length()).contains("/")) continue;
                JsonObject recipe;
                try {
                    recipe = JsonParser.parseString(read(jar, entry)).getAsJsonObject();
                } catch (RuntimeException e) {
                    continue;
                }
                String type = recipe.has("type") ? recipe.get("type").getAsString() : "";
                JsonElement resultEl = recipe.get("result");
                if (resultEl == null || !resultEl.isJsonObject()) continue;
                JsonObject result = resultEl.getAsJsonObject();
                if (!result.has("id")) continue;
                String resultId = result.get("id").getAsString();
                BigDecimal sellPrice = sell.get(resultId);
                if (sellPrice == null) continue;
                int resultCount = result.has("count") ? result.get("count").getAsInt() : 1;

                List<Ingredient> ingredients = ingredientsOf(type, recipe);
                if (ingredients == null) continue;

                BigDecimal cost = BigDecimal.ZERO;
                boolean resolvable = true;
                for (Ingredient ing : ingredients) {
                    BigDecimal unit = cheapestBuy(ing.spec(), new HashSet<>());
                    if (unit == null) {
                        resolvable = false;
                        break;
                    }
                    cost = cost.add(unit.multiply(BigDecimal.valueOf(ing.multiplier())));
                }
                if (!resolvable) continue;

                checked++;
                BigDecimal outputValue = sellPrice.multiply(BigDecimal.valueOf(resultCount));
                if (outputValue.compareTo(cost) > 0) {
                    failures.add(entry.getName() + " -> " + resultId + " x" + resultCount
                            + " bán=" + outputValue + " > mua nguyên liệu=" + cost);
                }
            }
        }
        assertTrue(checked > 100, "Phải duyệt được nhiều recipe vanilla, thực tế: " + checked);
        assertTrue(failures.isEmpty(), "Có vòng mua–chế–bán có lãi:\n" + String.join("\n", failures));
    }

    @Test
    void diamondAndNetheriteArmorCostMoreThanRecipeIngredients() throws Exception {
        int checked = 0;
        try (ZipFile jar = new ZipFile(minecraftJar().toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("data/minecraft/recipe/") || !name.endsWith(".json")) continue;
                if (name.substring("data/minecraft/recipe/".length()).contains("/")) continue;
                JsonObject recipe = JsonParser.parseString(read(jar, entry)).getAsJsonObject();
                String type = recipe.has("type") ? recipe.get("type").getAsString() : "";
                JsonElement resultEl = recipe.get("result");
                if (resultEl == null || !resultEl.isJsonObject() || !resultEl.getAsJsonObject().has("id")) continue;
                String resultId = resultEl.getAsJsonObject().get("id").getAsString();
                if (!(resultId.startsWith("minecraft:diamond_") || resultId.startsWith("minecraft:netherite_"))) {
                    continue;
                }
                if (!resultId.endsWith("_helmet") && !resultId.endsWith("_chestplate")
                        && !resultId.endsWith("_leggings") && !resultId.endsWith("_boots")) continue;
                BigDecimal resultBuy = buy.get(resultId);
                if (resultBuy == null) continue;

                List<Ingredient> ingredients = ingredientsOf(type, recipe);
                if (ingredients == null) continue;
                BigDecimal cost = BigDecimal.ZERO;
                boolean any = false;
                for (Ingredient ing : ingredients) {
                    BigDecimal unit = cheapestBuy(ing.spec(), new HashSet<>());
                    if (unit == null) continue;
                    any = true;
                    cost = cost.add(unit.multiply(BigDecimal.valueOf(ing.multiplier())));
                }
                if (!any) continue;
                checked++;
                assertTrue(resultBuy.compareTo(cost) > 0,
                        "Trang bị phải đắt hơn nguyên liệu: " + resultId + " buy=" + resultBuy
                                + " cost=" + cost);
            }
        }
        assertTrue(checked >= 8, "Phải kiểm được 8 món giáp kim cương/netherite, thực tế: " + checked);
    }

    private record Ingredient(JsonElement spec, int multiplier) {
    }

    private static List<Ingredient> ingredientsOf(String type, JsonObject recipe) {
        List<Ingredient> out = new ArrayList<>();
        switch (type) {
            case "minecraft:crafting_shaped" -> {
                JsonObject key = recipe.getAsJsonObject("key");
                JsonArray pattern = recipe.getAsJsonArray("pattern");
                Map<Character, Integer> counts = new HashMap<>();
                for (JsonElement row : pattern) {
                    String s = row.getAsString();
                    for (int i = 0; i < s.length(); i++) {
                        char c = s.charAt(i);
                        if (c != ' ') counts.merge(c, 1, Integer::sum);
                    }
                }
                for (Map.Entry<Character, Integer> e : counts.entrySet()) {
                    JsonElement spec = key.get(String.valueOf(e.getKey()));
                    if (spec != null) out.add(new Ingredient(spec, e.getValue()));
                }
                return out;
            }
            case "minecraft:crafting_shapeless" -> {
                for (JsonElement ing : recipe.getAsJsonArray("ingredients")) {
                    out.add(new Ingredient(ing, 1));
                }
                return out;
            }
            case "minecraft:smelting", "minecraft:blasting", "minecraft:smoking",
                    "minecraft:campfire_cooking", "minecraft:stonecutting" -> {
                if (recipe.has("ingredient")) out.add(new Ingredient(recipe.get("ingredient"), 1));
                return out;
            }
            case "minecraft:smithing_transform" -> {
                if (recipe.has("base")) out.add(new Ingredient(recipe.get("base"), 1));
                if (recipe.has("addition")) out.add(new Ingredient(recipe.get("addition"), 1));
                if (recipe.has("template")) out.add(new Ingredient(recipe.get("template"), 1));
                return out;
            }
            case "minecraft:crafting_transmute" -> {
                if (recipe.has("input")) out.add(new Ingredient(recipe.get("input"), 1));
                if (recipe.has("material")) out.add(new Ingredient(recipe.get("material"), 1));
                return out;
            }
            default -> {
                return null;
            }
        }
    }

    private static BigDecimal cheapestBuy(JsonElement spec, Set<String> visitingTags) {
        if (spec == null) return null;
        if (spec.isJsonPrimitive()) {
            String id = spec.getAsString();
            if (id.startsWith("#")) return cheapestTag(id, visitingTags);
            return buy.get(id);
        }
        if (spec.isJsonArray()) {
            BigDecimal best = null;
            for (JsonElement e : spec.getAsJsonArray()) {
                BigDecimal c = cheapestBuy(e, visitingTags);
                if (c != null && (best == null || c.compareTo(best) < 0)) best = c;
            }
            return best;
        }
        if (spec.isJsonObject()) {
            JsonObject o = spec.getAsJsonObject();
            if (o.has("item")) return buy.get(o.get("item").getAsString());
            if (o.has("tag")) return cheapestTag("#" + o.get("tag").getAsString(), visitingTags);
        }
        return null;
    }

    private static BigDecimal cheapestTag(String tag, Set<String> visiting) {
        if (!visiting.add(tag)) return null;
        BigDecimal best = null;
        for (String v : tags.getOrDefault(tag, List.of())) {
            BigDecimal c = v.startsWith("#") ? cheapestTag(v, visiting)
                    : buy.get(v);
            if (c != null && (best == null || c.compareTo(best) < 0)) best = c;
        }
        visiting.remove(tag);
        return best;
    }
}
