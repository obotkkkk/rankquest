package com.rankquest.veso;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ve so la vat pham that: CustomData chua ticket id, lore co ngay phat hanh va 00:00. */
class VesoItemTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        VesoConfig config = new VesoConfig();
        config.normalize();
        VesoConfig.install(config);
    }

    @AfterAll
    static void cleanup() {
        VesoConfig.reset();
    }

    @Test
    void ticketItemCarriesIdDateAndExpiry() {
        ItemStack ticket = VesoItemFactory.create("veso-0123456789abcdef", "2026-12-18");

        assertEquals(Items.PAPER, ticket.getItem());
        assertEquals("veso-0123456789abcdef", VesoItemFactory.ticketId(ticket));
        assertEquals(1, ticket.get(DataComponents.MAX_STACK_SIZE));
        String lore = ticket.get(DataComponents.LORE).lines().stream()
                .map(component -> component.getString())
                .reduce("", (a, b) -> a + "\n" + b);
        assertTrue(lore.contains("2026-12-18"), "Lore phai co ngay phat hanh: " + lore);
        assertTrue(lore.contains("00:00"), "Lore phai ghi moc het han 00:00: " + lore);
        assertTrue(ticket.get(DataComponents.CUSTOM_NAME).getString().contains("VÉ SỐ"));
    }

    @Test
    void plainPaperIsNotATicket() {
        assertNull(VesoItemFactory.ticketId(new ItemStack(Items.PAPER)));
        assertNull(VesoItemFactory.ticketId(ItemStack.EMPTY));
        assertNull(VesoItemFactory.ticketId(null));
    }

    @Test
    void ticketIdSurvivesCopy() {
        ItemStack ticket = VesoItemFactory.create("veso-xyz", "2026-12-18");
        ItemStack copy = ticket.copy();
        assertEquals("veso-xyz", VesoItemFactory.ticketId(copy));
        assertFalse(copy.isEmpty());
    }
}
