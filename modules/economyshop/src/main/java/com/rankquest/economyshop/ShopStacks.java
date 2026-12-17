package com.rankquest.economyshop;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.Map;

/** Tạo ItemStack thật từ định nghĩa vật phẩm trong cấu hình. */
public final class ShopStacks {

    private ShopStacks() {
    }

    /** Stack gốc (count 1) dùng để trao cho người chơi. */
    public static ItemStack create(ShopItemDef def) {
        Identifier itemLoc = Identifier.parse(def.itemId());
        Item item = BuiltInRegistries.ITEM.get(itemLoc)
                .map(Holder.Reference::value)
                .orElseThrow(() -> new IllegalArgumentException("Vật phẩm không tồn tại: " + def.itemId()));
        ItemStack stack = new ItemStack(item);

        if (!def.enchantments().isEmpty()) {
            applyEnchantments(stack, def.enchantments());
        }
        if (def.potionId() != null) {
            Identifier potionLoc = Identifier.parse(def.potionId());
            Holder.Reference<Potion> potion = BuiltInRegistries.POTION.get(potionLoc)
                    .orElseThrow(() -> new IllegalArgumentException("Loại thuốc không tồn tại: " + def.potionId()));
            stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
        }
        return stack;
    }

    private static void applyEnchantments(ItemStack stack, Map<String, Integer> enchantments) {
        MinecraftServer server = RankQuestAPI.isReady() ? RankQuestAPI.server() : null;
        if (server == null) {
            throw new IllegalStateException("Chưa có registry phù phép của server để tạo vật phẩm.");
        }
        var registry = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (Map.Entry<String, Integer> entry : enchantments.entrySet()) {
            Identifier loc = Identifier.tryParse(entry.getKey());
            if (loc == null) {
                throw new IllegalArgumentException("Phù phép không hợp lệ: " + entry.getKey());
            }
            Holder.Reference<Enchantment> holder = registry.get(loc)
                    .orElseThrow(() -> new IllegalArgumentException("Phù phép không tồn tại: " + entry.getKey()));
            mutable.set(holder, entry.getValue());
        }
        stack.set(EnchantmentHelper.getComponentType(stack), mutable.toImmutable());
    }
}
