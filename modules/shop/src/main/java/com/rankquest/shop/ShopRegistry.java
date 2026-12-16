package com.rankquest.shop;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Registry công khai cho Shop Hub.
 *
 * <p>Module khác lấy registry qua {@link RankQuestShop#getRegistry()} và đăng ký
 * {@link ShopEntry}. Slot 0 (Set Shop Rank) và slot 1 (Shop VIP) là nội bộ,
 * được bảo vệ; module ngoài chỉ được đăng ký slot 2..4. Registry từ chối trùng
 * ID, trùng slot, slot ngoài 0..4 và không cho ghi đè hoặc hủy Shop nội bộ.</p>
 */
public final class ShopRegistry {
    public static final int HUB_SIZE = 5;
    public static final int MIN_SLOT = ShopEntry.MIN_SLOT;
    public static final int MAX_SLOT = ShopEntry.MAX_SLOT;
    public static final String RANK_SHOP_ID = "rank";
    public static final int RANK_SHOP_SLOT = 0;
    public static final String VIP_SHOP_ID = "vip-rank";
    public static final int VIP_SHOP_SLOT = 1;
    private static final Set<String> PROTECTED_IDS = Set.of(
            RANK_SHOP_ID, "set-rank", "shop-rank",
            VIP_SHOP_ID, "shop-vip", "vip");

    private final Map<String, ShopEntry> shopsById = new LinkedHashMap<>();
    private final Map<Integer, String> shopIdBySlot = new HashMap<>();

    public ShopRegistry() {
    }

    public static ShopRegistry create() {
        return new ShopRegistry();
    }

    /**
     * Đăng ký một Shop. Trả về true nếu thành công; ném IllegalArgumentException
     * nếu ID/slot trùng, slot ngoài phạm vi hoặc cố ghi đè Shop nội bộ.
     * Module ngoài chỉ được dùng slot 2..4.
     */
    public synchronized boolean registerShop(ShopEntry entry) {
        if (entry == null) {
            throw new IllegalArgumentException("ShopEntry không được null.");
        }
        String id = entry.id();
        if (isProtectedId(id)) {
            throw new IllegalArgumentException("Không thể ghi đè Shop nội bộ: " + id);
        }
        if (shopsById.containsKey(id)) {
            throw new IllegalArgumentException("Id Shop đã được đăng ký: " + id);
        }
        int slot = entry.slot();
        if (slot < MIN_SLOT || slot > MAX_SLOT) {
            throw new IllegalArgumentException("Slot Shop phải nằm trong khoảng 0..4: " + slot);
        }
        if (isProtectedSlot(slot)) {
            throw new IllegalArgumentException("Slot " + slot + " là Shop nội bộ, "
                    + "module ngoài chỉ được đăng ký slot 2..4.");
        }
        if (shopIdBySlot.containsKey(slot)) {
            throw new IllegalArgumentException("Slot " + slot + " đã có Shop: "
                    + shopIdBySlot.get(slot));
        }
        shopsById.put(id, entry);
        shopIdBySlot.put(slot, id);
        return true;
    }

    /** Dùng nội bộ cho các Shop có sẵn của module (Set Shop Rank, Shop VIP). */
    synchronized void registerBuiltIn(ShopEntry entry) {
        if (entry == null) {
            throw new IllegalArgumentException("ShopEntry không được null.");
        }
        String id = entry.id();
        if (shopsById.containsKey(id)) {
            throw new IllegalArgumentException("Id Shop nội bộ đã được đăng ký: " + id);
        }
        int slot = entry.slot();
        if (slot < MIN_SLOT || slot > MAX_SLOT) {
            throw new IllegalArgumentException("Slot Shop phải nằm trong khoảng 0..4: " + slot);
        }
        if (shopIdBySlot.containsKey(slot)) {
            throw new IllegalArgumentException("Slot " + slot + " đã có Shop: "
                    + shopIdBySlot.get(slot));
        }
        shopsById.put(id, entry);
        shopIdBySlot.put(slot, id);
    }

    /**
     * Hủy đăng ký Shop theo ID. Trả về true nếu có Shop bị hủy.
     * Các Shop nội bộ (Set Shop Rank, Shop VIP) luôn được bảo vệ và không thể hủy.
     */
    public synchronized boolean unregisterShop(String shopId) {
        if (shopId == null || shopId.isBlank()) {
            return false;
        }
        if (isProtectedId(shopId) && shopsById.containsKey(shopId)) {
            throw new IllegalArgumentException("Không thể hủy Shop nội bộ: " + shopId);
        }
        ShopEntry removed = shopsById.remove(shopId);
        if (removed == null) {
            return false;
        }
        shopIdBySlot.remove(removed.slot());
        return true;
    }

    public synchronized Optional<ShopEntry> getShop(String shopId) {
        if (shopId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(shopsById.get(shopId));
    }

    public synchronized boolean hasShop(String shopId) {
        return shopId != null && shopsById.containsKey(shopId);
    }

    public synchronized boolean isRegistered(String shopId) {
        return hasShop(shopId);
    }

    public synchronized boolean containsShop(String shopId) {
        return hasShop(shopId);
    }

    /** Danh sách snapshot các Shop đang đăng ký theo thứ tự đăng ký. */
    public synchronized Collection<ShopEntry> getRegisteredShops() {
        return List.copyOf(shopsById.values());
    }

    public synchronized Optional<ShopEntry> getShopAtSlot(int slot) {
        if (slot < MIN_SLOT || slot > MAX_SLOT) {
            return Optional.empty();
        }
        String id = shopIdBySlot.get(slot);
        return id == null ? Optional.empty() : Optional.ofNullable(shopsById.get(id));
    }

    // Các alias tương thích với tên cũ trong repo.
    public synchronized List<ShopEntry> all() {
        return List.copyOf(shopsById.values());
    }

    public synchronized ShopEntry byId(String shopId) {
        return shopId == null ? null : shopsById.get(shopId);
    }

    public synchronized ShopEntry atSlot(int slot) {
        return getShopAtSlot(slot).orElse(null);
    }

    private static boolean isProtectedId(String id) {
        return PROTECTED_IDS.contains(id);
    }

    private static boolean isProtectedSlot(int slot) {
        return slot == RANK_SHOP_SLOT || slot == VIP_SHOP_SLOT;
    }
}
