package com.rankquest.auctionhouse;

import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

/** Serialize ItemStack 1.21.11 giu TOAN BO data components (enchant, custom name, lore, damage...). */
public final class AhSerializer {
    private AhSerializer() {}

    public static String encode(ItemStack stack, RegistryAccess registryAccess) {
        if (stack == null || stack.isEmpty()) {
            throw new IllegalArgumentException("Không có vật phẩm");
        }
        RegistryOps<net.minecraft.nbt.Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registryAccess);
        net.minecraft.nbt.Tag tag = ItemStack.CODEC.encodeStart(ops, stack)
                .getOrThrow(error -> new IllegalArgumentException(error));
        return tag.toString();
    }

    public static ItemStack decode(String snbt, RegistryAccess registryAccess) {
        if (snbt == null || snbt.isBlank()) return ItemStack.EMPTY;
        try {
            net.minecraft.nbt.Tag tag = TagParser.parseCompoundFully(snbt);
            RegistryOps<net.minecraft.nbt.Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registryAccess);
            return ItemStack.CODEC.parse(ops, tag).getOrThrow(error -> new IllegalArgumentException(error));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalArgumentException("NBT vật phẩm không hợp lệ", e);
        }
    }
}
