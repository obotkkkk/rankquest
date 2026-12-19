package com.rankquest.gachapet;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GpBuffPlanTest {

    @Test void commonPetsHaveZeroPotionBuffs() {
        List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_MOVEMENT_SPEED, "20",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25"),
                GpPetRarity.COMMON, 0, 0, 0);
        assertTrue(buffs.isEmpty(), "Pet Thường không được có buff potion");
    }

    @Test void uncommonPetsHaveOneOrTwoBuffs() {
        // Pet nhiều stat -> cắt về tối đa 2
        List<GpBuffPlan.Buff> many = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_MOVEMENT_SPEED, "15",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "15",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "15",
                        GpPetStatSchema.ATTR_MINING_EFFICIENCY, "15",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "1"),
                GpPetRarity.UNCOMMON, 1, 2, 1);
        assertTrue(many.size() >= 1 && many.size() <= 2,
                "Trung Bình phải 1-2 buff: " + many.size());
        // Pet ít stat -> bổ sung tới tối thiểu 1
        List<GpBuffPlan.Buff> few = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.07"),
                GpPetRarity.UNCOMMON, 1, 2, 1);
        assertEquals(1, few.size());
        assertEquals("speed", few.get(0).effectId());
    }

    @Test void rarePetsHaveTwoOrThreeBuffs() {
        List<GpBuffPlan.Buff> many = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_MOVEMENT_SPEED, "15",
                        GpPetStatSchema.ATTR_ATTACK_POWER, "25",
                        GpPetStatSchema.ATTR_DAMAGE_REDUCTION, "20",
                        GpPetStatSchema.ATTR_HEALTH_REGEN, "2"),
                GpPetRarity.RARE, 2, 3, 2);
        assertTrue(many.size() >= 2 && many.size() <= 3,
                "Thượng Cổ phải 2-3 buff: " + many.size());
        List<GpBuffPlan.Buff> few = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.10"),
                GpPetRarity.RARE, 2, 3, 2);
        assertEquals(2, few.size(), "phải bổ sung đủ sàn 2 buff cho Thượng Cổ");
    }

    @Test void amplifierCappedByRarity() {
        // Pet Thượng Cổ attack 200% -> amplifier lớn nhưng bị chặn ở rareMaxAmplifier = 2
        List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_ATTACK_POWER, "200"),
                GpPetRarity.RARE, 2, 3, 2);
        assertEquals(2, buffs.size(), "phải đủ sàn 2 buff của Thượng Cổ (top-up Speed)");
        assertEquals(2, buffs.get(0).amplifier(), "amplifier phải bị chặn theo cấp");
        assertEquals("strength", buffs.get(0).effectId());
    }

    @Test void amplifierNeverNegativeOrNaN() {
        List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(
                Map.of(GpPetStatSchema.ATTR_MOVEMENT_SPEED, "abc"),
                GpPetRarity.UNCOMMON, 1, 2, 1);
        assertEquals(1, buffs.size());
        assertEquals(0, buffs.get(0).amplifier());
    }

    @Test void everyRegistryPetFitsItsRarityBuffBudget() {
        for (GpPetRegistry.PetDef def : GpPetRegistry.all()) {
            int min = switch (def.rarity()) {
                case UNCOMMON -> 1;
                case RARE -> 2;
                default -> 0;
            };
            int max = switch (def.rarity()) {
                case UNCOMMON -> 2;
                case RARE -> 3;
                default -> 0;
            };
            int amp = switch (def.rarity()) {
                case UNCOMMON -> 1;
                case RARE -> 2;
                default -> 0;
            };
            List<GpBuffPlan.Buff> buffs = GpBuffPlan.plan(def.attributes(), def.rarity(), min, max, amp);
            assertTrue(buffs.size() >= min && buffs.size() <= max,
                    "pet " + def.typeId() + " (" + def.rarity() + ") phải có " + min + "-"
                            + max + " buff, thực tế: " + buffs.size());
        }
    }
}
