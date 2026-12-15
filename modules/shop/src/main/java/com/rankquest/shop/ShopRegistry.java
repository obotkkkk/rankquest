package com.rankquest.shop;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ShopRegistry {
    public static final int HUB_SIZE = 6;

    private final Map<String, ShopCategory> shops = new LinkedHashMap<>();

    public synchronized boolean register(ShopCategory category) {
        if (category == null) {
            throw new IllegalArgumentException("Danh mục cửa hàng không được null.");
        }
        if (shops.size() >= HUB_SIZE) {
            throw new IllegalStateException("Hub cửa hàng chỉ hỗ trợ tối đa 6 shop.");
        }
        String id = category.id();
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Id cửa hàng không được trống.");
        }
        if (shops.containsKey(id)) {
            throw new IllegalArgumentException("Id cửa hàng trùng: " + id);
        }
        shops.put(id, category);
        return true;
    }

    public synchronized List<ShopCategory> all() {
        return List.copyOf(shops.values());
    }

    public synchronized ShopCategory byId(String id) {
        return shops.get(id);
    }

    public synchronized ShopCategory atSlot(int slot) {
        int index = switch (slot) {
            case 11 -> 0;
            case 13 -> 1;
            case 15 -> 2;
            case 20 -> 3;
            case 22 -> 4;
            case 24 -> 5;
            default -> -1;
        };
        if (index < 0) {
            return null;
        }
        List<ShopCategory> values = new ArrayList<>(shops.values());
        return index < values.size() ? values.get(index) : null;
    }
}
