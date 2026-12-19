package com.rankquest.gachapet.mixin;

import com.rankquest.gachapet.GpPetController;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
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
 *   <li><b>Luc ẩn:</b> nếu pet ĐÃ pair từ trước, {@link #rankquest$invokeRemovePlayer}
 *       (invoker {@code removePlayer}) được gọi để chủ nhận packet remove ngay.</li>
 *   <li><b>Khi hiện lại:</b> gọi {@link #rankquest$invokeUpdatePlayer} để pair lại NGAY
 *       (vanilla gửi đầy đủ spawn + metadata + trang bị qua {@code sendPairingData});
 *       ngoài ra vòng {@code updatePlayers} mỗi tick cũng tự pair lại nếu lỡ sót.</li>
 * </ul>
 *
 * <p>Vì sao chọn cách này (theo yêu cầu "kiểm tra API thực tế, không tự giả định"):</p>
 * <ul>
 *   <li>Không dùng {@code invisible = true} - đó là ẩn TOÀN SERVER, sai spec.</li>
 *   <li>Không gửi packet tay từng loại: toàn bộ spawn/metadata/giáp do vanilla
 *       {@code ServerEntity.sendPairingData} lo → không mất đồng bộ, không entity giả.</li>
 *   <li>An toàn khi viewer vào/ra server, đổi dimension, respawn, restart - tracking do
 *       vanilla quản lý; mixin chỉ quyết định "cho pair hay không".</li>
 *   <li>Không đụng hitbox/AI/combat, không packet spam (chỉ khi trạng thái đổi).</li>
 * </ul>
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class PetTrackingMixin {

    /** Entity đang được tracker theo dõi (cùng package-private field của vanilla). */
    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "updatePlayer(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At("HEAD"), cancellable = true)
    private void rankquest$hidePetFromOwner(ServerPlayer player, CallbackInfo ci) {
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
