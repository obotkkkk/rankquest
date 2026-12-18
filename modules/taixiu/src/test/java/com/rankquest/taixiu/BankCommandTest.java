package com.rankquest.taixiu;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** /rq bank la lenh quy may chu duy nhat, nhan [ngân hàng] thay cho [Tài Xỉu]. */
class BankCommandTest {

    @Test
    void bankOutputUsesNganHangLabel() {
        assertTrue(TaiXiuCommands.BANK_PREFIX.contains("ngân hàng"),
                "Nhan quy phai la [ngân hàng]: " + TaiXiuCommands.BANK_PREFIX);
        assertFalse(TaiXiuCommands.BANK_PREFIX.toLowerCase(java.util.Locale.ROOT).contains("tài xỉu"),
                "Khong duoc con nhan tai xiu trong output quy: " + TaiXiuCommands.BANK_PREFIX);
    }
}
