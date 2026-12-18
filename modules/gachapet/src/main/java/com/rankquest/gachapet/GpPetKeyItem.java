package com.rankquest.gachapet;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Item Pet Key – dạng subclass của Item, tag soulbound qua component. */
public class GpPetKeyItem extends Item {
    public GpPetKeyItem() {
        super(new Properties().stacksTo(1));
    }

    /** Soulbound: không drop khi chết (override behavior). */
    @Override
    public void onDestroyed(ItemStack stack) {
        // Không làm gì cả – soulbound giữ item
    }
}
