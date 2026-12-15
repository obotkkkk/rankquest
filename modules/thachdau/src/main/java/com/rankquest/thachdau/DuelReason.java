package com.rankquest.thachdau;

/**
 * Ma ly do ket thuc tran (luu trong DB, on dinh, khong phai cau chu hien thi).
 * Cau chu tieng Viet lay tu config.messages theo ma nay.
 */
public enum DuelReason {

    /** Bi chinh doi thu giet. */
    KILLED_BY_OPPONENT,
    /** Tu vong do nguyen nhan khac (mob, nga, nguoi thu ba...). */
    DEATH,
    /** Thoat game / mat ket noi. */
    QUIT,
    /** No totem. */
    TOTEM,
    /** Het gio. */
    TIMEOUT,
    /** Ca hai cung thoa dieu kien thua trong mot tick. */
    BOTH_DOWN,
    /** Admin huy. */
    ADMIN,
    /** Doi sang creative/spectator giua tran. */
    GAMEMODE,
    /** Khoi dong lai server. */
    RESTART,
    /** Khong tru duoc cuoc (chap nhan that bai). */
    STAKE_FAILED,
    /** Khong kich hoat duoc tran. */
    ACTIVATE_FAILED;

    public static DuelReason parse(String raw) {
        if (raw == null) {
            return null;
        }
        for (DuelReason reason : values()) {
            if (reason.name().equalsIgnoreCase(raw.trim())) {
                return reason;
            }
        }
        return null;
    }

    /** Cau chu tieng Viet tuong ung trong config. */
    public String text(ThachDauConfig.Messages messages) {
        return switch (this) {
            case KILLED_BY_OPPONENT, DEATH -> messages.reasonDeath;
            case QUIT -> messages.reasonQuit;
            case TOTEM -> messages.reasonTotem;
            case TIMEOUT -> messages.reasonTimeUp;
            case BOTH_DOWN -> messages.reasonBothDown;
            case ADMIN -> messages.reasonAdmin;
            case GAMEMODE -> messages.reasonGamemode;
            case RESTART -> messages.reasonRestart;
            case STAKE_FAILED, ACTIVATE_FAILED -> messages.reasonStakeFailed;
        };
    }
}
