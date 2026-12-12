package com.rankquest.top.mixin;

import com.rankquest.top.TopEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ghi nho block do nguoi choi dat, de TOP Tho Mo chi tinh block tu nhien. */
@Mixin(net.minecraft.world.item.BlockItem.class)
public abstract class BlockPlaceMixin {

    @Inject(method = "place", at = @At("RETURN"))
    private void rankquest$onPlace(net.minecraft.world.item.context.BlockPlaceContext context,
                                   CallbackInfoReturnable<net.minecraft.world.InteractionResult> cir) {
        if (!cir.getReturnValue().consumesAction()) {
            return;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        TopEvents.onPlace(player, context.getLevel(), context.getClickedPos());
    }
}
