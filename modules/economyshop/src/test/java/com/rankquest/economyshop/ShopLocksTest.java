package com.rankquest.economyshop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopLocksTest {

    @Test
    void oneLockPerPlayerCaseInsensitive() {
        assertTrue(ShopLocks.tryLock("Jok"));
        assertFalse(ShopLocks.tryLock("jok"));
        assertFalse(ShopLocks.tryLock("JOK"));
        ShopLocks.unlock("jok");
        assertTrue(ShopLocks.tryLock("Jok"));
        ShopLocks.unlock("Jok");
    }

    @Test
    void differentPlayersDoNotBlockEachOther() {
        assertTrue(ShopLocks.tryLock("Alice"));
        assertTrue(ShopLocks.tryLock("Bob"));
        ShopLocks.unlock("Alice");
        ShopLocks.unlock("Bob");
    }
}
