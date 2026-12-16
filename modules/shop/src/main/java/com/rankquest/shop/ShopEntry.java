package com.rankquest.shop;

import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Một Shop đăng ký vào hub /shopgui.
 *
 * <p>Slot hợp lệ từ 0 đến 4 tương ứng 5 ô của GUI Hopper. Entry là bất biến;
 * icon được sao chép khi tạo và khi đọc để module khác không vô tình sửa item
 * đang dùng trong GUI.</p>
 */
public final class ShopEntry {
    public static final int MIN_SLOT = 0;
    public static final int MAX_SLOT = 4;

    private final String id;
    private final String displayName;
    private final ItemStack icon;
    private final Supplier<ItemStack> iconSupplier;
    private final int slot;
    private final String description;
    private final ShopOpenHandler openHandler;

    public ShopEntry(String id, String displayName, ItemStack icon, int slot,
                     String description, ShopOpenHandler openHandler) {
        this(id, displayName, icon == null ? null : icon.copy(),
                null, slot, description, openHandler);
    }

    ShopEntry(String id, String displayName, Supplier<ItemStack> iconSupplier, int slot,
              String description, ShopOpenHandler openHandler) {
        this(id, displayName, null, Objects.requireNonNull(iconSupplier, "Icon Shop không được null."),
                slot, description, openHandler);
    }

    private ShopEntry(String id, String displayName, ItemStack icon, Supplier<ItemStack> iconSupplier,
                      int slot, String description, ShopOpenHandler openHandler) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Id Shop không được để trống.");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("Tên hiển thị Shop không được để trống.");
        }
        if (slot < MIN_SLOT || slot > MAX_SLOT) {
            throw new IllegalArgumentException(
                    "Slot Shop phải nằm trong khoảng " + MIN_SLOT + ".." + MAX_SLOT + ", nhận: " + slot);
        }
        Objects.requireNonNull(openHandler, "OpenHandler Shop không được null.");

        this.id = id.trim();
        this.displayName = displayName;
        this.icon = icon;
        this.iconSupplier = iconSupplier;
        this.slot = slot;
        this.description = description == null ? "" : description;
        this.openHandler = openHandler;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public ItemStack icon() {
        if (iconSupplier != null) {
            return iconSupplier.get().copy();
        }
        return icon == null ? null : icon.copy();
    }

    public int slot() {
        return slot;
    }

    public String description() {
        return description;
    }

    public ShopOpenHandler openHandler() {
        return openHandler;
    }

    public String getId() {
        return id();
    }

    public String getDisplayName() {
        return displayName();
    }

    public ItemStack getIcon() {
        return icon();
    }

    public int getSlot() {
        return slot();
    }

    public String getDescription() {
        return description();
    }

    public ShopOpenHandler getOpenHandler() {
        return openHandler();
    }
}
