package com.rankquest.thachdau;

/** Trang thai mot tran thach dau. */
public enum DuelState {
    /** Da chap nhan, dang tru tien cuoc cua hai ben. */
    STAKING,
    /** Ca hai da cuoc xong, tran dang dien ra. */
    ACTIVE,
    /** Co nguoi thang, da chot ket qua. */
    FINISHED,
    /** Hoa (het gio, ca hai cung thua, doi che do choi, admin huy...). */
    DRAW,
    /** Huy truoc khi tran bat dau. */
    CANCELLED;

    public boolean incomplete() {
        return this == STAKING || this == ACTIVE;
    }

    public boolean open() {
        return incomplete();
    }

    public static DuelState fromDb(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Trang thai tran rong");
        }
        return switch (raw) {
            case "STAKING" -> STAKING;
            case "ACTIVE" -> ACTIVE;
            case "FINISHED" -> FINISHED;
            case "DRAW" -> DRAW;
            case "CANCELLED" -> CANCELLED;
            default -> throw new IllegalArgumentException("Trang thai tran khong hop le: " + raw);
        };
    }
}
