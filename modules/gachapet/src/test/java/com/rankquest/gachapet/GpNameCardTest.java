package com.rankquest.gachapet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Test Thẻ đổi tên Pet: làm sạch tên (mã màu, hex, giới hạn, rỗng). */
class GpNameCardTest {

    @Test void acceptsPlainAndColorNames() {
        assertEquals("Pet Của Tôi", GpNameCard.sanitizeName("Pet Của Tôi"));
        assertEquals("§6§lDragon §c❤", GpNameCard.sanitizeName("&6&lDragon &c❤"));
        assertEquals("§aPet", GpNameCard.sanitizeName("&aPet"));
        // hex &#FFAA00 -> §x§f§f§a§a§0§0
        String hex = GpNameCard.sanitizeName("&#FFAA00Warden ★");
        assertTrue(hex.startsWith("§x§f§f§a§a§0§0"), "hex sai format: " + hex);
        assertTrue(hex.contains("Warden ★"));
        // & thường không phải mã màu -> giữ nguyên
        assertEquals("A & B", GpNameCard.sanitizeName("A & B"));
    }

    @Test void rejectsBlankTooLongAndDangling() {
        assertNull(GpNameCard.sanitizeName(null));
        assertNull(GpNameCard.sanitizeName(""));
        assertNull(GpNameCard.sanitizeName("    "));
        // "&&&&" không phải mã màu nhưng vô hại -> chấp nhận (chỉ chặn rỗng/quá dài)
        assertEquals("&&&&", GpNameCard.sanitizeName("&&&&"));
        // 33 ký tự nhìn thấy -> từ chối
        assertNull(GpNameCard.sanitizeName("a".repeat(33)));
        // đúng 32 -> chấp nhận
        assertEquals(32, GpNameCard.sanitizeName("a".repeat(32)).length());
        // § lở lửng cuối -> bị bỏ (không ăn ký tự sau)
        String out = GpNameCard.sanitizeName("Abc§");
        assertEquals("Abc", out);
    }

    @Test void visibleLengthSkipsColorCodes() {
        // &6&lDragon &c❤ : mã màu không tính vào 32 ký tự
        String longName = "&6&l" + "x".repeat(30) + "&c❤";
        String cleaned = GpNameCard.sanitizeName(longName);
        assertNotNull(cleaned, "30 ký tự + mã màu vẫn phải hợp lệ");
    }
}
