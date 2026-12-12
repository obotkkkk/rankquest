package com.rankquest;

import com.rankquest.util.NameKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameKeyTest {

    @Test
    void chuanHoaTen() {
        assertEquals("jok", NameKey.of("  Jok  "));
        assertEquals("jok", NameKey.of("JOK"));
        assertEquals("", NameKey.of(null));
        assertEquals("", NameKey.of("   "));
    }

    @Test
    void hopLeVaSoSanh() {
        assertTrue(NameKey.isValid("Bot1"));
        assertFalse(NameKey.isValid("  "));
        assertTrue(NameKey.same("Jok", " jok "));
        assertFalse(NameKey.same("Jok", "Jok2"));
    }
}
