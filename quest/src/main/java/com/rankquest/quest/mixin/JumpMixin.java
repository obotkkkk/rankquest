package com.rankquest.quest.mixin;

import com.rankquest.quest.QuestEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bat su kien nhay: LivingEntity.jumpFromGround() */
@Mixin(LivingEntity.class)
public abstract class JumpMixin {

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void rankquest$onJump(CallbackInfo ci) {
        if ((Object) this instanceof Player player) {
            QuestEvents.onJump(player);
        }
    }
}
