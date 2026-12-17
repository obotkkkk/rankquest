package com.rankquest.economyshop;

import java.util.List;

/** Một danh mục trong shop, giữ đúng thứ tự khai báo trong file cấu hình. */
public record ShopCategoryDef(String id, String name, String iconItemId, List<ShopItemDef> items) {
    public ShopCategoryDef {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
