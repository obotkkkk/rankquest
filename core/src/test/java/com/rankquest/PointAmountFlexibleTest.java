package com.rankquest;

import com.rankquest.util.PointAmount;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PointAmountFlexibleTest {

    private static BigDecimal parse(String raw) {
        return PointAmount.parseFlexible(raw);
    }

    @Test void plainNumbersStillWork() {
        assertEquals(0, parse("50000").compareTo(BigDecimal.valueOf(50000)));
        // /pay yêu cầu số nguyên Point - số lẻ không nguyên bị từ chối (kể cả không hậu tố)
        assertThrows(IllegalArgumentException.class, () -> parse("1,5"));
    }

    @Test void kSuffixMeansThousand() {
        assertEquals(0, parse("50k").compareTo(BigDecimal.valueOf(50000)));
        assertEquals(0, parse("500k").compareTo(BigDecimal.valueOf(500000)));
        assertEquals(0, parse("2.5k").compareTo(BigDecimal.valueOf(2500)));
        assertEquals(0, parse("2,5k").compareTo(BigDecimal.valueOf(2500)));
        assertEquals(0, parse("50K").compareTo(BigDecimal.valueOf(50000)));
        assertEquals(0, parse("50K ").compareTo(BigDecimal.valueOf(50000)));
    }

    @Test void mSuffixMeansMillion() {
        assertEquals(0, parse("1m").compareTo(BigDecimal.valueOf(1000000)));
        assertEquals(0, parse("1.5m").compareTo(BigDecimal.valueOf(1500000)));
        assertEquals(0, parse("1,5m").compareTo(BigDecimal.valueOf(1500000)));
        assertEquals(0, parse("2M").compareTo(BigDecimal.valueOf(2000000)));
    }

    @Test void rejectNegativeZeroAndJunk() {
        assertThrows(IllegalArgumentException.class, () -> parse("-50k"));
        assertThrows(IllegalArgumentException.class, () -> parse("0"));
        assertThrows(IllegalArgumentException.class, () -> parse("0k"));
        assertThrows(IllegalArgumentException.class, () -> parse("k"));
        assertThrows(IllegalArgumentException.class, () -> parse("m"));
        assertThrows(IllegalArgumentException.class, () -> parse("abc"));
        assertThrows(IllegalArgumentException.class, () -> parse("NaN"));
        assertThrows(IllegalArgumentException.class, () -> parse("Infinity"));
        assertThrows(IllegalArgumentException.class, () -> parse("1.5x"));
        assertThrows(IllegalArgumentException.class, () -> parse("1kk"));
        assertThrows(IllegalArgumentException.class, () -> parse("1mm"));
        assertThrows(IllegalArgumentException.class, () -> parse(""));
        assertThrows(IllegalArgumentException.class, () -> parse(null));
        assertThrows(IllegalArgumentException.class, () -> parse("50 k k"));
    }

    @Test void rejectNonIntegerPointResults() {
        // 1.5555k = 1555.5 Point -> không phải số nguyên Point
        assertThrows(IllegalArgumentException.class, () -> parse("1.5555k"));
        assertThrows(IllegalArgumentException.class, () -> parse("0.0000005m"));
    }

    @Test void rejectOverflow() {
        assertThrows(IllegalArgumentException.class, () -> parse("9999999999999999m"));
        assertThrows(IllegalArgumentException.class, () -> parse("1000000000000000"));
    }

    @Test void parseLegacyUnchanged() {
        assertEquals(0, PointAmount.parse("50000").compareTo(BigDecimal.valueOf(50000)));
        assertThrows(IllegalArgumentException.class, () -> PointAmount.parse("-1"));
    }
}
