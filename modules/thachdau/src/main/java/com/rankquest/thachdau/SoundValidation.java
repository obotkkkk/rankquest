package com.rankquest.thachdau;

import java.util.ArrayList;
import java.util.List;

/**
 * Kiem tra id am thanh trong registry luc nap va tat rieng am thanh sai.
 * Thuan Java: registry duoc dua vao qua {@link SoundIdValidator}.
 */
public final class SoundValidation {

    public static final float MIN_VOLUME = 0.05f;
    public static final float MAX_VOLUME = 1.0f;
    public static final float MIN_PITCH = 0.5f;
    public static final float MAX_PITCH = 2.0f;

    private SoundValidation() {
    }

    /**
     * Sua truc tiep {@code sounds}: id sai/rong -> tat (null), volume/pitch ngoai khoang -> kep.
     *
     * @return danh sach canh bao de log
     */
    public static List<String> apply(ThachDauConfig.Sounds sounds, SoundIdValidator validator) {
        List<String> warnings = new ArrayList<>();
        if (sounds == null) {
            return warnings;
        }
        sounds.request = check("sounds.request", sounds.request, validator, warnings);
        sounds.accepted = check("sounds.accepted", sounds.accepted, validator, warnings);
        sounds.rejected = check("sounds.rejected", sounds.rejected, validator, warnings);
        sounds.win = check("sounds.win", sounds.win, validator, warnings);
        sounds.lose = check("sounds.lose", sounds.lose, validator, warnings);
        sounds.draw = check("sounds.draw", sounds.draw, validator, warnings);
        sounds.broadcast = check("sounds.broadcast", sounds.broadcast, validator, warnings);
        return warnings;
    }

    private static SoundSpec check(String key, SoundSpec spec, SoundIdValidator validator,
                                   List<String> warnings) {
        if (spec == null) {
            return null;
        }
        if (spec.isOff()) {
            warnings.add(key + " rong, tat am thanh nay");
            return null;
        }
        if (validator != null && !validator.exists(spec.id)) {
            warnings.add(key + ".id='" + spec.id + "' khong co trong registry, tat am thanh nay");
            return null;
        }
        float volume = clamp(key + ".volume", spec.volume, MIN_VOLUME, MAX_VOLUME, warnings);
        float pitch = clamp(key + ".pitch", spec.pitch, MIN_PITCH, MAX_PITCH, warnings);
        if (volume != spec.volume || pitch != spec.pitch) {
            spec.volume = volume;
            spec.pitch = pitch;
        }
        return spec;
    }

    private static float clamp(String key, float value, float min, float max, List<String> warnings) {
        if (Float.isNaN(value) || value < min || value > max) {
            float fixed = Float.isNaN(value) ? min : Math.max(min, Math.min(max, value));
            warnings.add(key + "=" + value + " ngoai khoang " + min + ".." + max + ", dung " + fixed);
            return fixed;
        }
        return value;
    }
}
