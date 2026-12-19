package com.rankquest.rank;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PrefixTextTest {

    @Test void sanitizeKeepsInteriorSpacesExactly() {
        assertEquals("[ dev ] ", PrefixText.sanitize("[ dev ] "));
        assertEquals("[  nhiều   khoảng trắng  ]", PrefixText.sanitize("[  nhiều   khoảng trắng  ]"));
    }

    @Test void sanitizeKeepsColorCodesAndSpecialChars() {
        assertEquals("§8[§7 dev §8] §7", PrefixText.sanitize("§8[§7 dev §8] §7"));
        assertEquals("§6§l✦ VIP §r✦", PrefixText.sanitize("§6§l✦ VIP §r✦"));
        assertEquals("❖ Tên Rank ❖", PrefixText.sanitize("❖ Tên Rank ❖"));
    }

    @Test void sanitizeDropsOnlyDanglingSectionSign() {
        assertEquals("[ dev ]", PrefixText.sanitize("[ dev ]§"));
        assertEquals("§7dev", PrefixText.sanitize("§7dev"));
    }

    @Test void sanitizeNeverDropsLetters() {
        String prefix = "§8[§7 dev §8] §7";
        assertEquals(prefix, PrefixText.sanitize(prefix));
        assertTrue(PrefixText.sanitize(prefix).contains("dev"));
    }

    @Test void chatPlainSeparatesPrefixAndName() {
        assertEquals("[ dev ] <jokhehe> ", PrefixText.chatPlain("[ dev ]", "jokhehe"));
        assertEquals("§8[§7 dev §8] §7 <jokhehe> ",
                PrefixText.chatPlain("§8[§7 dev §8] §7", "jokhehe"));
        assertEquals("[ dev ] <jokhehe> ", PrefixText.chatPlain("[ dev ] ", "jokhehe"));
        assertEquals("<jokhehe> ", PrefixText.chatPlain("", "jokhehe"));
    }

    @Test void visibleLengthIgnoresCodes() {
        assertEquals(7, PrefixText.visibleLength("§8[§7 dev §8]"));
        assertEquals(0, PrefixText.visibleLength(""));
    }

    @Test void truncateCountsVisibleCharsOnlyAndNeverSplitsCodePair() {
        String long_ = "§a§l★ Rank Dài Quá 24 Ký Tự Rồi ★§r";
        String cut = PrefixText.truncate(long_, 24);
        assertTrue(PrefixText.visibleLength(cut) <= 24,
                "tối đa 24 ký tự nhìn thấy: " + PrefixText.visibleLength(cut));
        assertTrue(cut.endsWith("§r"));
        for (int i = 0; i < cut.length(); i++) {
            if (cut.charAt(i) == '§' && i + 1 < cut.length()) {
                i++;
            } else if (cut.charAt(i) == '§') {
                fail("dangling § trong: " + cut);
            }
        }
    }

    @Test void truncateKeepsShortPrefixIntact() {
        assertEquals("§8[§7 dev §8] §7", PrefixText.truncate("§8[§7 dev §8] §7", 24));
    }
}
