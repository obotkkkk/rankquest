package com.rankquest.thachdau;

/**
 * Mot am thanh trong config: id registry + volume + pitch.
 * id rong hoac null = tat am thanh do.
 */
public final class SoundSpec {

    public String id;
    public float volume = 1.0f;
    public float pitch = 1.0f;

    public SoundSpec() {
    }

    public SoundSpec(String id, float volume, float pitch) {
        this.id = id;
        this.volume = volume;
        this.pitch = pitch;
    }

    public boolean isOff() {
        return id == null || id.isBlank();
    }

    public SoundSpec copy() {
        return new SoundSpec(id, volume, pitch);
    }

    @Override
    public String toString() {
        return "SoundSpec{" + id + " @" + volume + "/" + pitch + "}";
    }
}
