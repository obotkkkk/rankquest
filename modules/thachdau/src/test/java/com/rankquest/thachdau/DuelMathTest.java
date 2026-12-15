package com.rankquest.thachdau;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DuelMathTest {

    @Test
    void feeLamTronDenDonViGanNhat() {
        assertEquals(100L, DuelMath.fee(2000L, 5), "2000*5% = 100");
        assertEquals(101L, DuelMath.fee(2010L, 5), "100.5 -> 101 (lam tron len)");
        assertEquals(0L, DuelMath.fee(1010L, 0), "0% khong thu phi");
        assertEquals(0L, DuelMath.fee(0L, 5));
        assertEquals(1000L, DuelMath.fee(1000L, 100), "100% lay het");
    }

    @Test
    void prizeBangPoolTruFee() {
        long pool = DuelMath.pool(1005);
        assertEquals(2010L, pool);
        assertEquals(101L, DuelMath.fee(pool, 5));
        assertEquals(1909L, DuelMath.prize(pool, 5));
        assertEquals(pool - DuelMath.fee(pool, 5), DuelMath.prize(pool, 5));
    }

    @Test
    void hoaKhongThuPhi() {
        // hoa/huy khong goi DuelMath.fee; kiem tra bang so du trong test engine.
        assertEquals(0L, DuelMath.fee(DuelMath.pool(1000), 0));
        assertEquals(2000L, DuelMath.prize(2000L, 0));
    }

    @Test
    void gioiHanInt() {
        assertTrue(DuelMath.fitsInt(2_000_000_000L));
        assertFalse(DuelMath.fitsInt(2_147_483_648L));
        assertFalse(DuelMath.fitsInt(-1L));
    }

    @Test
    void khoaIdempotencyChuaIdVaNameKey() {
        assertEquals("thachdau:stake:12:notch", DuelKeys.stake(12L, "Notch"));
        assertEquals("thachdau:stake:12:notch", DuelKeys.stake(12L, "NOTCH"),
                "hoa/thuong cho cung mot khoa");
        assertEquals("thachdau:refund:7:binh", DuelKeys.refund(7L, " Binh "));
        assertEquals("thachdau:prize:7:binh", DuelKeys.prize(7L, "binh"));
        assertThrows(IllegalArgumentException.class, () -> DuelKeys.stake(1L, "  "));
    }

    @Test
    void maLyDoCoCauChuTuongUng() {
        ThachDauConfig.Messages messages = new ThachDauConfig.Messages();
        assertEquals(messages.reasonDeath, DuelReason.DEATH.text(messages));
        assertEquals(messages.reasonDeath, DuelReason.KILLED_BY_OPPONENT.text(messages));
        assertEquals(messages.reasonQuit, DuelReason.QUIT.text(messages));
        assertEquals(messages.reasonTotem, DuelReason.TOTEM.text(messages));
        assertEquals(messages.reasonTimeUp, DuelReason.TIMEOUT.text(messages));
        assertEquals(messages.reasonBothDown, DuelReason.BOTH_DOWN.text(messages));
        assertEquals(messages.reasonAdmin, DuelReason.ADMIN.text(messages));
        assertEquals(messages.reasonGamemode, DuelReason.GAMEMODE.text(messages));
        assertEquals(messages.reasonRestart, DuelReason.RESTART.text(messages));
        assertEquals(DuelReason.RESTART, DuelReason.parse("restart"));
        assertEquals(null, DuelReason.parse("khong-co"));
    }
}
