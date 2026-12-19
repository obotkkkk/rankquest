package com.rankquest.gachapet.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Đọc entity của {@code ChunkMap.TrackedEntity} qua @Accessor.
 *
 * <p><b>Vì sao dùng @Accessor thay vì @Shadow:</b> value của @Accessor là CHUỖI, được
 * remap sang intermediary lúc build (đã xác minh trong jar: "entityMap" -> "field_18242")
 * nên chạy đúng trên server thật; @Shadow là tên field khai báo — cần refmap mà build
 * hiện tại không sinh -> transformation fail trên production. Đây là cách đọc entity
 * an toàn cho cả dev (mojmap) lẫn server thật (intermediary).</p>
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public interface TrackedEntityAccessor {

    @Accessor("entity")
    Entity rankquest$entity();
}
