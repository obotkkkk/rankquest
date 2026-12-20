package com.rankquest.anxin;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Test logic ăn xin (thuần túy): config + bộ đếm ngày. */
class AnXinConfigTest {

    @Test void normalizeSane() {
        AnXinConfig cfg = new AnXinConfig();
        cfg.notifyRadius = -10;
        cfg.cooldownSeconds = -5;
        cfg.dailyLimit = -1;
        cfg.normalize();
        assertEquals(0.0, cfg.notifyRadius, "âm -> 0 = toàn server");
        assertEquals(0, cfg.cooldownSeconds);
        assertEquals(0, cfg.dailyLimit);
        assertNotNull(cfg.messages.beg);
        assertTrue(cfg.messages.beg.contains("{player}"));
    }

    @Test void begMessageReferencesBothiForDonations() {
        // Đúng spec: cơ chế cho tiền là /bothi (đã được xác định), không tự chế giao dịch
        AnXinConfig cfg = new AnXinConfig();
        cfg.normalize();
        assertTrue(cfg.messages.beg.contains("/bothi"),
                "thông báo ăn xin phải hướng dẫn người cho dùng /bothi");
    }

    @Test void dailyCounterWorks() throws Exception {
        AnXinCommands commands = new AnXinCommands();
        Method bump = AnXinCommands.class.getDeclaredMethod("bumpDaily", UUID.class);
        bump.setAccessible(true);
        UUID id = UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            bump.invoke(commands, id);
        }
        Method used = AnXinCommands.class.getDeclaredMethod("usedToday", UUID.class);
        used.setAccessible(true);
        assertEquals(3, ((Integer) used.invoke(commands, id)).intValue());
    }
}
