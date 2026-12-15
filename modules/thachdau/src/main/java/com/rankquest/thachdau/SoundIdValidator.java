package com.rankquest.thachdau;

/** Kiem tra id am thanh co ton tai trong registry hay khong (adapter cua Minecraft). */
@FunctionalInterface
public interface SoundIdValidator {

    boolean exists(String id);
}
