package com.rankquest.taixiu;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Nguon su that duy nhat cho hien thi. Thread DB cong bo, thread server doc.
 * Version chi tang tren thread DB va chi khi noi dung that su doi.
 */
public final class DisplayBus {

    private final AtomicLong nextVersion = new AtomicLong();
    private final AtomicReference<DisplayState> current = new AtomicReference<>();
    private final AtomicReference<Consumer<DisplayState>> observer =
            new AtomicReference<>(state -> {
            });

    public DisplayState current() {
        return current.get();
    }

    /** Dung cho test/giam sat; chay tren thread DB. */
    public void observe(Consumer<DisplayState> listener) {
        observer.set(listener == null ? state -> {
        } : listener);
    }

    /** Cong bo trang thai phien sau khi da commit. Chi goi tren thread DB. */
    public DisplayState publishSession(TaiXiuRepository.SessionRecord session,
                                       List<TaiXiuRepository.BetRecord> activeBets,
                                       boolean acceptingBets, boolean renewedEmpty, long now) {
        Objects.requireNonNull(session);
        Objects.requireNonNull(activeBets);
        long tai = 0L;
        long xiu = 0L;
        for (TaiXiuRepository.BetRecord bet : activeBets) {
            if ("TAI".equals(bet.side())) {
                tai = saturatedAdd(tai, bet.amount());
            } else if ("XIU".equals(bet.side())) {
                xiu = saturatedAdd(xiu, bet.amount());
            }
        }
        int durationSec = sessionDurationSeconds(session);
        return publish(new DisplayState(0L, session.id(), stateOf(session.state()),
                session.lockAt(), session.closesAt(), durationSec, !activeBets.isEmpty(),
                acceptingBets && "OPEN".equals(session.state()) && now < session.lockAt(),
                tai, xiu, renewedEmpty, now));
    }

    public DisplayState clear(long now) {
        DisplayState previous = current.get();
        if (previous != null && previous.state() == DisplayState.State.NONE) {
            return previous;
        }
        return publish(new DisplayState(0L, 0L, DisplayState.State.NONE,
                0L, 0L, 0, false, false, 0L, 0L, false, now));
    }

    private DisplayState publish(DisplayState draft) {
        DisplayState previous = current.get();
        if (previous != null && previous.sameContent(draft)) {
            return previous;
        }
        DisplayState next = new DisplayState(nextVersion.incrementAndGet(), draft.sessionId(),
                draft.state(), draft.lockAtMs(), draft.closesAtMs(), draft.durationSec(),
                draft.hasBets(), draft.acceptingBets(), draft.taiStake(), draft.xiuStake(),
                draft.renewedEmpty(), draft.publishedAtMs());
        current.set(next);
        observer.get().accept(next);
        return next;
    }

    /** Tong tien cuoc chi de hien thi: khong bao gio nem loi vao luong tien. */
    private static long saturatedAdd(long left, long right) {
        long sum = left + right;
        return sum < 0L ? Long.MAX_VALUE : sum;
    }

    static DisplayState.State stateOf(String sessionState) {
        return switch (sessionState) {
            case "OPEN" -> DisplayState.State.OPEN;
            case "LOCKED" -> DisplayState.State.LOCKED;
            case "RESULTED" -> DisplayState.State.RESULTED;
            default -> DisplayState.State.NONE;
        };
    }

    static int sessionDurationSeconds(TaiXiuRepository.SessionRecord session) {
        long span = Math.subtractExact(session.closesAt(), session.createdAt());
        long seconds = Math.max(1L, span / 1_000L);
        return (int) Math.min(Integer.MAX_VALUE, seconds);
    }
}
