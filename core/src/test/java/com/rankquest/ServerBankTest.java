package com.rankquest;

import com.rankquest.bank.ServerBankManager;
import com.rankquest.db.DatabaseManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerBankTest {

    @Test
    void thapPhanAmVaIdempotency(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        ServerBankManager bank = new ServerBankManager(db);
        try {
            var first = bank.addDecimalSync(new BigDecimal("12.34"), "nap",
                    "bank:test:1", "test");
            assertTrue(first.ok());
            assertEquals(new BigDecimal("12.34"), bank.balanceDecimalSync());

            assertTrue(bank.addDecimalSync(new BigDecimal("0.66"), "nap",
                    "bank:test:2", "test").ok());
            assertEquals(new BigDecimal("13"), bank.balanceDecimalSync());

            var replay = bank.adjustDecimalSync(new BigDecimal("100"), "retry",
                    "bank:test:2", "test");
            assertTrue(replay.ok());
            assertEquals(new BigDecimal("13"), replay.balance());

            var negative = bank.adjustDecimalSync(new BigDecimal("-14"), "rut",
                    "bank:test:3", "test");
            assertFalse(negative.ok());
            assertEquals(new BigDecimal("13"), bank.balanceDecimalSync());
        } finally {
            db.close();
        }
    }

    @Test
    void chanTranVaSetAm(@TempDir Path dir) {
        DatabaseManager db = new DatabaseManager(dir.resolve("rankquest"));
        db.init();
        ServerBankManager bank = new ServerBankManager(db);
        try {
            assertTrue(bank.setDecimalSync(BigDecimal.valueOf(Long.MAX_VALUE), "set",
                    null, "test").ok());
            assertFalse(bank.addDecimalSync(BigDecimal.ONE, "tran",
                    "bank:overflow", "test").ok());

            var negative = bank.setDecimalSync(new BigDecimal("-1"), "set-am",
                    null, "test");
            assertFalse(negative.ok());
            assertEquals(BigDecimal.valueOf(Long.MAX_VALUE), bank.balanceDecimalSync());
        } finally {
            db.close();
        }
    }
}
