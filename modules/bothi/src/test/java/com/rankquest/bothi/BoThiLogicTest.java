package com.rankquest.bothi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Test logic bố thí (thuần túy - config + predicate tiêm vào). */
class BoThiLogicTest {

    private static BoThiConfig cfg(long min, long max, int cooldownSec) {
        BoThiConfig cfg = new BoThiConfig();
        cfg.minPoint = min;
        cfg.maxPoint = max;
        cfg.cooldownSeconds = cooldownSec;
        cfg.normalize();
        return cfg;
    }

    @Test void validateRejectsSelfBotAndBadAmount() {
        // predicate: tên bắt đầu bằng "bot" là bot (giả lập PermissionManager)
        BoThiLogic logic = new BoThiLogic(cfg(100, 0, 0),
                name -> name.toLowerCase(java.util.Locale.ROOT).startsWith("bot"));
        // tự cho chính mình
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "steve", 500).ok());
        // bot
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Bot01", 500).ok());
        // số tiền <= 0
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", 0).ok());
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", -5).ok());
        // thiếu tên
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "", 500).ok());
    }

    @Test void validateAmountBounds() {
        BoThiLogic logic = new BoThiLogic(cfg(100, 1000, 0), name -> false);
        assertTrue(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", 500).ok());
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", 50).ok(),
                "dưới min phải từ chối");
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", 2000).ok(),
                "trên max phải từ chối");
    }

    @Test void cooldownEnforcedPerPlayer() throws Exception {
        BoThiLogic logic = new BoThiLogic(cfg(100, 0, 1), name -> false);
        var a = java.util.UUID.randomUUID();
        var b = java.util.UUID.randomUUID();
        assertTrue(logic.validate(a, "Steve", "Alex", 500).ok());
        // a vừa dùng -> cooldown; b vẫn dùng được
        assertFalse(logic.validate(a, "Steve", "Alex", 500).ok());
        assertTrue(logic.validate(b, "Bob", "Alex", 500).ok());
        // đợi hết cooldown (1s)
        Thread.sleep(1100);
        assertTrue(logic.validate(a, "Steve", "Alex", 500).ok());
    }

    @Test void disabledModuleRejectsAll() {
        BoThiConfig cfg = cfg(100, 0, 0);
        cfg.enabled = false;
        BoThiLogic logic = new BoThiLogic(cfg, name -> false);
        assertFalse(logic.validate(java.util.UUID.randomUUID(), "Steve", "Alex", 500).ok());
    }
}
