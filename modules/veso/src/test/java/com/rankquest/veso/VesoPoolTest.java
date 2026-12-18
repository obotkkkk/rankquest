package com.rankquest.veso;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kiem tra pool 400 vat pham: dung so luong, khong trung, ton tai trong registry 1.21.11. */
class VesoPoolTest {

    /** Item ky thuat / khong kiem duoc - khong duoc phep nam trong pool. */
    private static final Set<String> FORBIDDEN = Set.of(
            "minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:barrier",
            "minecraft:light", "minecraft:command_block", "minecraft:chain_command_block",
            "minecraft:repeating_command_block", "minecraft:structure_block",
            "minecraft:structure_void", "minecraft:jigsaw", "minecraft:bedrock",
            "minecraft:spawner", "minecraft:end_portal_frame", "minecraft:debug_stick",
            "minecraft:command_block_minecart", "minecraft:knowledge_book",
            "minecraft:test_block", "minecraft:test_instance_block");

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void poolHasExactlyFourHundredUniqueItems() {
        List<String> pool = VesoItems.pool();
        assertEquals(400, pool.size(), "Pool phai co dung 400 vat pham");
        assertEquals(400, new HashSet<>(pool).size(), "Pool khong duoc trung item id");
        assertEquals(VesoItems.SLOTS, 7, "Ve so co dung 7 o");
    }

    @Test
    void everyPoolItemExistsInRegistryAndIsNotTechnical() {
        for (String itemId : VesoItems.pool()) {
            Identifier id = Identifier.tryParse(itemId);
            assertNotNull(id, "Item id khong hop le: " + itemId);
            assertTrue(BuiltInRegistries.ITEM.get(id).isPresent(),
                    "Item khong ton tai trong 1.21.11: " + itemId);
            assertFalse(FORBIDDEN.contains(itemId), "Item ky thuat khong duoc vao pool: " + itemId);
        }
    }

    @Test
    void rollReturnsSevenItemsFromPoolAllowingDuplicates() {
        Random random = new Random(1234);
        for (int i = 0; i < 200; i++) {
            String[] items = VesoItems.roll(random);
            assertEquals(7, items.length);
            for (String item : items) {
                assertTrue(VesoItems.contains(item), "Item ngoai pool: " + item);
            }
        }
        // Trung lap duoc phep: boc 400 lan 7 o khong the luon khac nhau
        Set<String> seen = new HashSet<>();
        boolean duplicated = false;
        for (int round = 0; round < 500 && !duplicated; round++) {
            for (String item : VesoItems.roll(random)) {
                if (!seen.add(item)) {
                    duplicated = true;
                    break;
                }
            }
        }
        assertTrue(duplicated, "Phai cho phep item trung lap");
    }

    @Test
    void displayNameIsReadable() {
        assertEquals("Diamond", VesoItems.displayName("minecraft:diamond"));
        assertEquals("Iron Chain", VesoItems.displayName("minecraft:iron_chain"));
        assertEquals("?", VesoItems.displayName(""));
    }
}
