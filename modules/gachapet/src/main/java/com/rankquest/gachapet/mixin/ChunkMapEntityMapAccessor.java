package com.rankquest.gachapet.mixin;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Truy cập map tracking entity của ChunkMap (vanilla giữ private).
 * Dùng để tìm {@code TrackedEntity} của Pet và bật/tắt hiển thị theo từng người xem
 * NGAY LẬP TỨC khi người chơi bấm Ẩn/Hiện Pet trong GUI (không phải chờ chu kỳ tick).
 */
@Mixin(ChunkMap.class)
public interface ChunkMapEntityMapAccessor {

    @Accessor("entityMap")
    Int2ObjectMap<Object> rankquest$entityMap();
}
