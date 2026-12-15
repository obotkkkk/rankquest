package com.rankquest.thachdau.mc.mixin;

import com.rankquest.thachdau.mc.TotemHook;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Bat su kien no totem (LivingEntity.checkTotemDeathProtection la private nen phai mixin).
 * require = 0: ban Minecraft khac khong ap duoc thi server van chay.
 */
@Mixin(LivingEntity.class)
public abstract class TotemPopMixin {

    @Inject(method = "checkTotemDeathProtection", at = @At("RETURN"), require = 0)
    private void rankquest$afterTotem(DamageSource source, CallbackInfoReturnable<Boolean> info) {
        if (!info.getReturnValueZ()) {
            return;
        }
        if ((Object) this instanceof ServerPlayer player) {
            TotemHook.onTotemPop(player.getName().getString());
        }
    }
}
