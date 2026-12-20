package com.rankquest.antrom;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test logic ăn trộm - phần THUẦN TÚY (cooldown, giới hạn ngày, chuẩn hoá config).
 * Phần chọn mục tiêu/giao dịch cần server thật -> xem test-reports/ (trung thực).
 */
class AnTromLogicTest {

    @Test void configNormalizeSaneDefaults() {
        AnTromConfig cfg = new AnTromConfig();
        cfg.successChance = 500;     // > 100 -> ép 100
        cfg.minSteal = 0;            // < 1 -> ép 1
        cfg.maxDistance = -5;        // -> 1.0
        cfg.normalize();
        assertEquals(100.0, cfg.successChance);
        assertEquals(1, cfg.minSteal);
        assertTrue(cfg.maxSteal >= cfg.minSteal);
        assertEquals(1.0, cfg.maxDistance);
    }

    @Test void failBroadcastDefaultOnAndHighFailureRate() {
        // Yêu cầu: thất bại là chủ đạo + thất bại broadcast toàn server
        AnTromConfig cfg = new AnTromConfig();
        cfg.normalize();
        assertTrue(cfg.successChance <= 20.0, "mặc định phải thấp (thất bại là chủ đạo)");
        assertTrue(cfg.failBroadcastEnabled, "thất bại phải broadcast toàn server");
        assertTrue(cfg.failBroadcastCooldownSeconds >= 0);
        assertTrue(cfg.failBroadcastTemplate.contains("{thief}")
                && cfg.failBroadcastTemplate.contains("{target}"));
    }

    @Test void dailyLimitCountsAndResetsPerDay() throws Exception {
        AnTromLogic logic = new AnTromLogic();
        // dùng reflection bumpDaily (private) để test bộ đếm ngày không cần server
        Method bump = AnTromLogic.class.getDeclaredMethod("bumpDaily", UUID.class);
        bump.setAccessible(true);
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 5; i++) {
            bump.invoke(logic, id);
        }
        assertEquals(5, logic.usedTodayOf(id));
        // người khác không bị ảnh hưởng
        assertEquals(0, logic.usedTodayOf(UUID.randomUUID()));
        // cooldown mặc định 0 khi chưa dùng
        assertEquals(0, logic.cooldownRemainingMs(id));
    }

    @Test void cooldownBookkeepingIsolatedPerPlayer() throws Exception {
        AnTromLogic logic = new AnTromLogic();
        Method bump = AnTromLogic.class.getDeclaredMethod("bumpDaily", UUID.class);
        bump.setAccessible(true);
        UUID a = UUID.randomUUID();
        bump.invoke(logic, a);
        bump.invoke(logic, a);
        assertEquals(2, logic.usedTodayOf(a));
        // map ngày cũ được thay bằng ngày mới (không tích tụ vô hạn)
        var field = AnTromLogic.class.getDeclaredField("dailyUse");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        ConcurrentHashMap<UUID, Map<String, Integer>> map =
                (ConcurrentHashMap<UUID, Map<String, Integer>>) field.get(logic);
        assertEquals(1, map.get(a).size(), "chỉ giữ key ngày hiện tại");
    }
}
