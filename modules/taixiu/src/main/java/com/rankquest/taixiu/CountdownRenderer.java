package com.rankquest.taixiu;

import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Bo ve thuan Java: nhan DisplayState moi va tra ve Frame moi khi noi dung hien thi doi.
 * Moc thoi gian duoc neo mot lan bang dong ho don dieu (nanoTime), sau do chi dung nanoTime.
 */
public final class CountdownRenderer {

    public record Frame(long sessionId, String text, float progress, boolean visible) {
    }

    private final LongSupplier nanoTime;
    private final LongSupplier wallClock;

    private DisplayState state;
    private long deadlineNanos;
    private long anchoredDeadlineMs = Long.MIN_VALUE;
    private int lastSeconds = Integer.MAX_VALUE;
    private Frame lastFrame;

    public CountdownRenderer() {
        this(System::nanoTime, System::currentTimeMillis);
    }

    public CountdownRenderer(LongSupplier nanoTime, LongSupplier wallClock) {
        this.nanoTime = Objects.requireNonNull(nanoTime);
        this.wallClock = Objects.requireNonNull(wallClock);
    }

    /** Tra ve null khi khong co gi doi (khong gui goi). */
    public Frame poll(DisplayState next) {
        if (next == null) {
            return null;
        }
        DisplayState previous = state;
        if (previous != null && next.version() < previous.version()) {
            return null;
        }
        if (previous == null || next.version() != previous.version()) {
            state = next;
            boolean reset = previous == null
                    || previous.sessionId() != next.sessionId()
                    || previous.state() != next.state()
                    || previous.renewedEmpty() != next.renewedEmpty();
            long deadlineMs = deadlineMs(next);
            if (reset || deadlineMs != anchoredDeadlineMs) {
                deadlineNanos = deadlineMs <= 0 ? 0L
                        : nanoTime.getAsLong()
                        + Math.multiplyExact(deadlineMs - wallClock.getAsLong(), 1_000_000L);
                anchoredDeadlineMs = deadlineMs;
            }
            if (reset) {
                lastSeconds = Integer.MAX_VALUE;
            }
        }
        if (!state.active()) {
            return emit(new Frame(0L, "", 0.0f, false));
        }

        long remainingNanos = Math.max(0L, deadlineNanos - nanoTime.getAsLong());
        int limit = Math.max(0, state.durationSec());
        int seconds = (int) Math.min(limit, ceilSeconds(remainingNanos));
        seconds = Math.min(seconds, lastSeconds);
        boolean secondsChanged = seconds != lastSeconds;
        lastSeconds = seconds;
        float progress = state.state() == DisplayState.State.RESULTED
                ? 0.0f
                : (secondsChanged || lastFrame == null
                        ? progress(state, remainingNanos) : lastFrame.progress());
        return emit(new Frame(state.sessionId(), text(state, seconds), progress, true));
    }

    /** Quen trang thai da ve (dung khi tat module / tat server). */
    public void reset() {
        state = null;
        lastFrame = null;
        lastSeconds = Integer.MAX_VALUE;
        anchoredDeadlineMs = Long.MIN_VALUE;
        deadlineNanos = 0L;
    }

    private Frame emit(Frame frame) {
        if (frame.equals(lastFrame)) {
            return null;
        }
        lastFrame = frame;
        return frame;
    }

    static String text(DisplayState state, int seconds) {
        String stakes = "§6Tài: §f" + state.taiStake() + " Point"
                + " §8| §cXỉu: §f" + state.xiuStake() + " Point §8| ";
        return switch (state.state()) {
            case OPEN -> stakes + "§7Còn §e" + seconds + "s§7 để đặt cược" + emptySuffix(state);
            case LOCKED -> stakes + "§7Đã khoá cược §8· §7kết quả sau §e" + seconds + "s";
            case RESULTED -> stakes + "§7Đang trả thưởng";
            case NONE -> "";
        };
    }

    static String emptySuffix(DisplayState state) {
        if (state.hasBets()) {
            return "";
        }
        return state.renewedEmpty()
                ? " §8(§7chưa có ai cược · phiên được gia hạn§8)"
                : " §8(§7chưa có cược§8)";
    }

    static long deadlineMs(DisplayState state) {
        return switch (state.state()) {
            case OPEN -> state.lockAtMs();
            case LOCKED -> state.closesAtMs();
            default -> 0L;
        };
    }

    static long legMillis(DisplayState state) {
        long lockWindow = Math.max(0L, state.closesAtMs() - state.lockAtMs());
        return switch (state.state()) {
            case OPEN -> Math.max(1L, (long) state.durationSec() * 1_000L - lockWindow);
            case LOCKED -> Math.max(1L, lockWindow);
            default -> 1L;
        };
    }

    static float progress(DisplayState state, long remainingNanos) {
        long remainingMs = Math.max(0L, remainingNanos / 1_000_000L);
        return progress(deadlineMs(state) - legMillis(state), deadlineMs(state),
                deadlineMs(state) - remainingMs);
    }

    /** Ty le con lai cua chang hien tai, kep trong 0..1. */
    public static float progress(long legStartMs, long deadlineMs, long nowMs) {
        long remaining = Math.max(0L, deadlineMs - nowMs);
        if (remaining == 0L) {
            return 0.0f;
        }
        long leg = Math.max(1L, deadlineMs - legStartMs);
        return (float) Math.max(0.0, Math.min(1.0, (double) remaining / leg));
    }

    /** So giay con lai lam tron len; 0 khi da qua moc. */
    public static long secondsRemaining(long deadlineMs, long nowMs) {
        long remaining = Math.max(0L, deadlineMs - nowMs);
        return remaining == 0L ? 0L : 1L + (remaining - 1L) / 1_000L;
    }

    static long ceilSeconds(long remainingNanos) {
        if (remainingNanos <= 0L) {
            return 0L;
        }
        return (remainingNanos + 999_999_999L) / 1_000_000_000L;
    }
}
