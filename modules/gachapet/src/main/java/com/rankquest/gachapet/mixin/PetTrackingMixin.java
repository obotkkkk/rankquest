package com.rankquest.gachapet.mixin;

import com.rankquest.gachapet.GpPetController;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>Ẩn Pet theo từng người xem (per-viewer visibility) - SPEC Ẩn/Hiện Pet.</b>
 *
 * <p>Mỗi entity được {@code ChunkMap.TrackedEntity} theo dõi và gửi packet tới từng
 * người chơi qua {@code updatePlayer(ServerPlayer)}:</p>
 * <ul>
 *   <li><b>Trong khi ẩn:</b> chặn HEAD {@code updatePlayer} khi người xem là CHỦ NHÂN
 *       đã bật "Ẩn Pet" → tracker không pair (không gửi spawn/metadata/giáp) tới client
 *       của chủ. Người chơi khác vẫn thấy bình thường.</li>
 *   <li><b>Luc ẩn:</b> nếu pet ĐÃ pair từ trước, invoker {@code removePlayer} được gọi
 *       để chủ nhận packet remove ngay.</li>
 *   <li><b>Khi hiện lại:</b> invoker {@code updatePlayer} pair lại NGAY (vanilla gửi
 *       đầy đủ spawn + metadata + trang bị).</li>
 * </ul>
 *
 * <p><b>Không dùng @Shadow</b> (cần refmap mà build không sinh → fail trên production) —
 * entity được đọc qua {@link TrackedEntityAccessor} (@Accessor chuỗi, được remap lúc
 * build). Nếu môi trường vẫn không tương thích, mixins.json required=false → tính năng
 * giảm cấp an toàn, không crash.</p>
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class PetTrackingMixin {

    @Inject(method = "updatePlayer(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At("HEAD"), cancellable = true)
    private void rankquest$hidePetFromOwner(ServerPlayer player, CallbackInfo ci) {
        Entity entity = ((TrackedEntityAccessor) (Object) this).rankquest$entity();
        if (GpPetController.isHiddenFrom(entity, player)) {
            ci.cancel();
        }
    }

    /** Gọi removePlayer của vanilla - bỏ tracking chủ ngay khi bấm "Ẩn Pet". */
    @Invoker("removePlayer")
    public abstract void rankquest$invokeRemovePlayer(ServerPlayer player);

    /** Gọi updatePlayer của vanilla - pair lại ngay khi bấm "Hiện Pet". */
    @Invoker("updatePlayer")
    public abstract void rankquest$invokeUpdatePlayer(ServerPlayer player);
}
