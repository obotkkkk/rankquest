package com.rankquest.top.mixin;

import com.rankquest.top.TopEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bat su kien sinh san: moi con non sinh ra +1 diem TOP chan nuoi. */
@Mixin(Animal.class)
public abstract class AnimalBreedMixin {

    @Inject(method = "finalizeSpawnChildFromBreeding", at = @At("TAIL"))
    private void rankquest$onBred(ServerLevel level, Animal mate, AgeableMob child, CallbackInfo ci) {
        TopEvents.onBred((Animal) (Object) this, child);
    }
}
