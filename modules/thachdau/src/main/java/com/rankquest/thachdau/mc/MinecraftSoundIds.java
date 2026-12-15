package com.rankquest.thachdau.mc;

import com.rankquest.thachdau.SoundIdValidator;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

/** Kiem tra id am thanh bang registry cua Minecraft (chi lop adapter). */
final class MinecraftSoundIds implements SoundIdValidator {

    @Override
    public boolean exists(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        Identifier key = Identifier.tryParse(id.trim());
        if (key == null) {
            return false;
        }
        return BuiltInRegistries.SOUND_EVENT.containsKey(key);
    }
}
