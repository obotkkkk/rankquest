package com.rankquest.taixiu;

/**
 * Anh chup bat bien cua mot lan hien thi thanh dem nguoc.
 * KHONG chua seed/seedHash: chi du lieu can de ve.
 * publishedAtMs la dong ho tuong tai luc cong bo (chi dung de neo mot lan).
 */
public record DisplayState(
        long version,
        long sessionId,
        State state,
        long lockAtMs,
        long closesAtMs,
        int durationSec,
        boolean hasBets,
        boolean acceptingBets,
        long taiStake,
        long xiuStake,
        boolean renewedEmpty,
        long publishedAtMs) {

    public enum State {
        NONE,
        OPEN,
        LOCKED,
        RESULTED
    }

    public boolean active() {
        return state != State.NONE;
    }

    /** So sanh noi dung hien thi, bo qua version. */
    public boolean sameContent(DisplayState other) {
        return other != null
                && sessionId == other.sessionId
                && state == other.state
                && lockAtMs == other.lockAtMs
                && closesAtMs == other.closesAtMs
                && durationSec == other.durationSec
                && hasBets == other.hasBets
                && acceptingBets == other.acceptingBets
                && taiStake == other.taiStake
                && xiuStake == other.xiuStake
                && renewedEmpty == other.renewedEmpty;
    }
}
