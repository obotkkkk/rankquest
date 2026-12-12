package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * U1: bo ve thuan Java, khong can Minecraft. Dong ho nanoTime/dong ho tuong deu gia lap duoc.
 * Hai test dau la hai test cu cua MinecraftTaiXiuNotifierTest, chuyen nguyen noi dung kiem tra
 * sang lop thuan Java (cung gia tri ky vong).
 */
class CountdownRendererTest {

    private static final long WALL = 1_700_000_000_000L;
    private static final long NANO = 5_000_000_000L;

    @Test
    void bossbarRemainsVisibleUntilTheSessionDeadline() {
        long openedAt = 1_000L;
        long closesAt = 61_000L;

        assertEquals(1.0f, CountdownRenderer.progress(openedAt, closesAt, openedAt));
        assertTrue(CountdownRenderer.progress(openedAt, closesAt, closesAt - 1) > 0.0f);
        assertEquals(0.0f, CountdownRenderer.progress(openedAt, closesAt, closesAt));
    }

    @Test
    void countdownRoundsRemainingTimeUp() {
        long closesAt = 61_000L;

        assertEquals(2, CountdownRenderer.secondsRemaining(closesAt, closesAt - 1_001));
        assertEquals(1, CountdownRenderer.secondsRemaining(closesAt, closesAt - 1));
        assertEquals(0, CountdownRenderer.secondsRemaining(closesAt, closesAt));
    }

    /** (i) + (vii) tick deu: so giay giam dan tung 1, moi giay dung mot frame. */
    @Test
    void demNguocDonDieuKhiTickDeu() {
        Fixture fixture = new Fixture();
        fixture.renderer.poll(open(1L, 1L, 60, false));
        List<Long> shown = new ArrayList<>();
        shown.add(55L);

        for (int i = 0; i < 1_100; i++) {
            fixture.time.advance(50L);
            CountdownRenderer.Frame frame = fixture.renderer.poll(open(1L, 1L, 60, false));
            if (frame != null) {
                shown.add(parseSeconds(frame));
            }
        }

        assertEquals(56, shown.size(), "moi giay hien thi dung mot lan: " + shown);
        assertEquals(55L, shown.get(0));
        assertEquals(0L, shown.get(shown.size() - 1));
        for (int i = 1; i < shown.size(); i++) {
            assertEquals(shown.get(i - 1) - 1, shown.get(i), "phai giam dung 1 giay: " + shown);
        }
    }

    /** (ii) server lag 3 giay: nhay dung toi so hien tai, khong lap, khong lui. */
    @Test
    void lagKhongLamSaiSoGiay() {
        Fixture fixture = new Fixture();
        List<Long> shown = new ArrayList<>();
        shown.add(parseSeconds(fixture.renderer.poll(open(1L, 1L, 60, false))));

        fixture.time.advance(3_000L);
        shown.add(parseSeconds(fixture.renderer.poll(open(1L, 1L, 60, false))));
        for (int i = 0; i < 10; i++) {
            fixture.time.advance(20L);
            CountdownRenderer.Frame frame = fixture.renderer.poll(open(1L, 1L, 60, false));
            if (frame != null) {
                shown.add(parseSeconds(frame));
            }
        }
        assertEquals(List.of(55L, 52L), shown);

        fixture.time.advance(800L);
        CountdownRenderer.Frame frame = fixture.renderer.poll(open(1L, 1L, 60, false));
        assertEquals(51L, parseSeconds(frame));
    }

    /** (iii) DisplayState cu den muon bi bo qua. */
    @Test
    void boQuaDisplayStateCu() {
        Fixture fixture = new Fixture();
        assertTrue(fixture.renderer.poll(open(2L, 1L, 60, false)) != null);

        assertNull(fixture.renderer.poll(open(1L, 1L, 60, false)));
        assertNull(fixture.renderer.poll(open(2L, 1L, 60, false)));

        fixture.time.advance(1_000L);
        assertEquals(54L, parseSeconds(fixture.renderer.poll(open(3L, 1L, 60, false))));
    }

    /** (iv) gia han phien trong: dung mot lan dat lai, mot frame, cung mot phien. */
    @Test
    void giaHanPhienTrongResetMotLan() {
        Fixture fixture = new Fixture();
        fixture.renderer.poll(open(1L, 1L, 60, false));
        fixture.time.advance(55_000L);
        assertEquals(0L, parseSeconds(fixture.renderer.poll(open(2L, 1L, 60, false))));

        DisplayState renewed = openAt(3L, 1L, fixture.time.wall() + 60_000L, 60, false, true);
        CountdownRenderer.Frame frame = fixture.renderer.poll(renewed);

        assertTrue(frame != null, "phai co dung mot frame dat lai");
        assertEquals(55L, parseSeconds(frame));
        assertTrue(frame.text().contains("chưa có ai cược · phiên được gia hạn"), frame.text());
        assertNull(fixture.renderer.poll(renewed), "khong duoc nhap nhay them");
    }

    /** (v) doi settime/reload giua phien: khong noi dung doi thi khong ve lai. */
    @Test
    void reloadGiuaPhienKhongLamNhayDongHo() {
        Fixture fixture = new Fixture();
        fixture.renderer.poll(open(1L, 1L, 60, false));
        fixture.time.advance(5_000L);
        assertEquals(50L, parseSeconds(fixture.renderer.poll(open(2L, 1L, 60, false))));

        // reload/advance phat lai dung noi dung cu (version moi, moc cu)
        assertNull(fixture.renderer.poll(open(3L, 1L, 60, false)));

        fixture.time.advance(500L);
        assertNull(fixture.renderer.poll(open(4L, 1L, 60, false)));

        // phien ke tiep voi settime 20 giay: chuyen sach sang phien moi
        DisplayState next = openAt(5L, 2L, fixture.time.wall() + 20_000L, 20, true, false);
        CountdownRenderer.Frame frame = fixture.renderer.poll(next);
        assertEquals(15L, parseSeconds(frame));
        assertEquals(2L, frame.sessionId());
    }

    /** (vi) khoi dong lai giua phien: doc DisplayState tu DB van dung gio. */
    @Test
    void khoiDongLaiGiuaPhienHienThiDung() {
        Fixture fixture = new Fixture();
        DisplayState restored = new DisplayState(1L, 7L, DisplayState.State.OPEN,
                WALL + 45_000L, WALL + 50_000L, 60, true, true, 100L, 50L, false, WALL - 10_000L);

        CountdownRenderer.Frame frame = fixture.renderer.poll(restored);

        assertEquals(45L, parseSeconds(frame));
        assertEquals(7L, frame.sessionId());
    }

    /** (viii) dong ho tuong nhay lui/tien 10 phut khong lam so giay nhay. */
    @Test
    void dongHoTuongNhayKhongLamSoGiayNhay() {
        Fixture fixture = new Fixture();
        assertEquals(55L, parseSeconds(fixture.renderer.poll(open(1L, 1L, 60, false))));

        fixture.time.jumpWall(-600_000L);
        assertNull(fixture.renderer.poll(open(1L, 1L, 60, false)));

        // version moi chi doi tien cuoc: moc khong doi nen khong neo lai
        CountdownRenderer.Frame sameDeadline = fixture.renderer.poll(open(2L, 1L, 60, false));
        assertNull(sameDeadline);

        fixture.time.jumpWall(600_000L);
        assertNull(fixture.renderer.poll(open(2L, 1L, 60, false)));

        fixture.time.advance(1_000L);
        assertEquals(54L, parseSeconds(fixture.renderer.poll(open(3L, 1L, 60, false))));
    }

    /** (ix) OPEN -> LOCKED -> RESULTED -> NONE -> phien moi. */
    @Test
    void chuyenTrangThaiDungChuVaDungMoc() {
        Fixture fixture = new Fixture();
        CountdownRenderer.Frame open = fixture.renderer.poll(open(1L, 1L, 60, false));
        assertTrue(open.text().contains("Còn §e55s§7 để đặt cược"), open.text());
        assertEquals(1.0f, open.progress(), 0.001f);

        fixture.time.advance(56_000L);
        assertEquals(0L, parseSeconds(fixture.renderer.poll(open(2L, 1L, 60, false))));

        DisplayState locked = locked(3L, 1L, fixture.time.wall() + 4_000L, false);
        CountdownRenderer.Frame lockedFrame = fixture.renderer.poll(locked);
        assertTrue(lockedFrame.text().contains("Đã khoá cược §8· §7kết quả sau §e4s"),
                lockedFrame.text());
        assertEquals(0.8f, lockedFrame.progress(), 0.001f);

        fixture.time.advance(4_000L);
        assertEquals(0L, parseSeconds(fixture.renderer.poll(
                locked(4L, 1L, fixture.time.wall(), false))));

        CountdownRenderer.Frame resulted = fixture.renderer.poll(resulted(5L, 1L));
        assertTrue(resulted.text().contains("Đang trả thưởng"), resulted.text());
        assertEquals(0.0f, resulted.progress(), 0.001f);
        assertNull(fixture.renderer.poll(resulted(5L, 1L)));

        CountdownRenderer.Frame hidden = fixture.renderer.poll(none(6L));
        assertFalse(hidden.visible());

        CountdownRenderer.Frame next = fixture.renderer.poll(openAt(7L, 2L,
                fixture.time.wall() + 60_000L, 60, false, false));
        assertTrue(next.visible());
        assertEquals(2L, next.sessionId());
        assertEquals(55L, parseSeconds(next));
        assertTrue(next.text().contains("chưa có cược"), next.text());
    }

    private static DisplayState open(long version, long sessionId, int durationSec,
                                     boolean renewedEmpty) {
        return openAt(version, sessionId, WALL + durationSec * 1_000L, durationSec,
                !renewedEmpty, renewedEmpty);
    }

    private static DisplayState openAt(long version, long sessionId, long closesAt,
                                       int durationSec, boolean hasBets, boolean renewedEmpty) {
        return new DisplayState(version, sessionId, DisplayState.State.OPEN,
                closesAt - 5_000L, closesAt, durationSec, hasBets, true,
                hasBets ? 100L : 0L, 0L, renewedEmpty, 0L);
    }

    private static DisplayState locked(long version, long sessionId, long closesAt,
                                       boolean renewedEmpty) {
        return new DisplayState(version, sessionId, DisplayState.State.LOCKED,
                closesAt - 5_000L, closesAt, 60, true, false, 100L, 0L, renewedEmpty, 0L);
    }

    private static DisplayState resulted(long version, long sessionId) {
        return new DisplayState(version, sessionId, DisplayState.State.RESULTED,
                0L, 0L, 60, true, false, 100L, 0L, false, 0L);
    }

    private static DisplayState none(long version) {
        return new DisplayState(version, 0L, DisplayState.State.NONE,
                0L, 0L, 0, false, false, 0L, 0L, false, 0L);
    }

    private static long parseSeconds(CountdownRenderer.Frame frame) {
        assertTrue(frame != null, "phai co frame");
        String text = frame.text();
        int marker = text.indexOf("§e");
        assertTrue(marker >= 0, "frame phai co so giay: " + text);
        int start = marker + 2;
        int end = start;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        return Long.parseLong(text.substring(start, end));
    }

    private static final class FakeTime {
        private long nanos = NANO;
        private long millis = WALL;

        LongSupplier nanoTime() {
            return () -> nanos;
        }

        LongSupplier wallClock() {
            return () -> millis;
        }

        long wall() {
            return millis;
        }

        void advance(long millisToAdd) {
            nanos += millisToAdd * 1_000_000L;
            millis += millisToAdd;
        }

        void jumpWall(long millisToAdd) {
            millis += millisToAdd;
        }
    }

    private static final class Fixture {
        private final FakeTime time = new FakeTime();
        private final CountdownRenderer renderer =
                new CountdownRenderer(time.nanoTime(), time.wallClock());
    }
}
