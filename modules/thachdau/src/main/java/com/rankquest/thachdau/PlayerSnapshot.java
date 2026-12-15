package com.rankquest.thachdau;

/**
 * Anh chup trang thai nguoi choi tai thoi diem xu ly lenh.
 * Adapter doc tren server thread roi truyen vao engine (thuan Java).
 */
public record PlayerSnapshot(String name, boolean online, boolean pvpAllowed, boolean canFight,
                             boolean allowedToParticipate, boolean bot) {

    public PlayerSnapshot {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Ten nguoi choi khong hop le");
        }
    }

    public static PlayerSnapshot offline(String name) {
        return new PlayerSnapshot(name, false, false, false, false, false);
    }
}
