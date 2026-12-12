package com.rankquest.top.mixin;

import com.rankquest.top.TopEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Bat su kien cau duoc do: FishingHook#retrieve(ItemStack) -> +1 diem TOP Cau Ca. */
@Mixin(net.minecraft.world.entity.projectile.FishingHook.class)
public abstract class FishingHookMixin {

    @Inject(method = "retrieve", at = @At("HEAD"))
    private void rankquest$onRetrieve(net.minecraft.world.item.ItemStack stack,
                                      CallbackInfoReturnable<Integer> cir) {
        var hook = (net.minecraft.world.entity.projectile.FishingHook) (Object) this;
        if (hook.getPlayerOwner() instanceof net.minecraft.server.level.ServerPlayer player) {
            TopEvents.onFishCaught(player);
        }
    }
}
