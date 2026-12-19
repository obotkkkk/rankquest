package com.rankquest.gachapet;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class GachaEngineTest {

    private GpConfig cfg() {
        GpConfig c = new GpConfig();
        c.normalize();
        return c;
    }

    @Test void chestPricesPositiveAndScaled() {
        GpConfig c = cfg();
        assertTrue(GachaEngine.chestPrice(c, "1") < GachaEngine.chestPrice(c, "2"));
        assertTrue(GachaEngine.chestPrice(c, "2") < GachaEngine.chestPrice(c, "3"));
        assertEquals(2500, GachaEngine.chestPrice(c, "2"));
        assertEquals(10000, GachaEngine.chestPrice(c, "3"));
    }

    @Test void oreRateIncreasesWithChestTierAndPointDecreases() {
        GpConfig c = cfg();
        int[] w1 = GachaEngine.weightsFor(c, "1");
        int[] w2 = GachaEngine.weightsFor(c, "2");
        int[] w3 = GachaEngine.weightsFor(c, "3");
        // Quặng/Item: Thường < Shulker < Ender
        assertTrue(w1[2] < w2[2] && w2[2] < w3[2],
                "tỉ lệ item phải tăng theo bậc rương: " + w1[2] + "/" + w2[2] + "/" + w3[2]);
        // Thẻ Point: càng VIP càng nhỏ
        assertTrue(w1[1] > w2[1] && w2[1] > w3[1],
                "tỉ lệ Point phải giảm theo bậc rương: " + w1[1] + "/" + w2[1] + "/" + w3[1]);
        // Key: tổng thể thấp hơn hẳn trước đây (trần 20%)
        assertTrue(w3[0] <= 20 && w1[0] <= 10, "Key phải bị siết");
    }

    @Test void rollTypeRespectsWeights() {
        // Trọng số 100% Key -> luôn Key
        assertEquals(GachaEngine.RewardType.KEY_PET,
                GachaEngine.rollType(new int[]{10, 0, 0, 0}));
        // Trọng số 100% rỗng -> luôn rỗng
        assertEquals(GachaEngine.RewardType.EMPTY,
                GachaEngine.rollType(new int[]{0, 0, 0, 10}));
        // Toàn 0 -> rỗng an toàn
        assertEquals(GachaEngine.RewardType.EMPTY,
                GachaEngine.rollType(new int[]{0, 0, 0, 0}));
        // Phân bố: 1000 lượt với 50/50 Key/Rỗng không lệch quá 20%
        int keys = 0;
        for (int i = 0; i < 1000; i++) {
            if (GachaEngine.rollType(new int[]{50, 0, 0, 50}) == GachaEngine.RewardType.KEY_PET) {
                keys++;
            }
        }
        assertTrue(keys > 300 && keys < 700, "phân bố quá lệch: " + keys);
    }

    @Test void weightsForChest3FavorsKeys() {
        GpConfig c = cfg();
        int[] w1 = GachaEngine.weightsFor(c, "1");
        int[] w3 = GachaEngine.weightsFor(c, "3");
        assertTrue(w3[0] > w1[0], "rương 3 phải dễ ra Key hơn rương 1");
    }

    @Test void rollKeyRarityRareMostlyInChest3() {
        GpConfig c = cfg();
        int rare1 = 0;
        int rare3 = 0;
        for (int i = 0; i < 2000; i++) {
            if (GachaEngine.rollKeyRarity(c, "1") == GpPetRarity.RARE) rare1++;
            if (GachaEngine.rollKeyRarity(c, "3") == GpPetRarity.RARE) rare3++;
        }
        assertTrue(rare3 > rare1, "Key RARE phải xuất hiện nhiều hơn ở rương 3: "
                + rare3 + " vs " + rare1);
    }

    @Test void pointCardTaxDownNotUp() {
        GpConfig c = cfg();
        c.pointCardTaxPercent = 10.0;
        // 105 * 10% = 10.5 -> làm tròn DOWN = 10
        assertEquals(10, GachaEngine.pointCardTax(c, 105));
        assertEquals(0, GachaEngine.pointCardTax(c, 9));
    }

    @Test void pickMissingPetExcludesOwned() {
        List<GpPetRegistry.PetDef> pool = GpPetRegistry.byRarity(GpPetRarity.COMMON);
        Set<String> owned = new HashSet<>();
        // Sở hữu tất cả trừ 1 (dạng core id "gp_xxx")
        for (int i = 0; i < pool.size() - 1; i++) {
            owned.add(pool.get(i).coreTypeId());
        }
        for (int trial = 0; trial < 50; trial++) {
            GpPetRegistry.PetDef picked = GachaEngine.pickMissingPet(pool, owned);
            assertNotNull(picked);
            assertEquals(pool.get(pool.size() - 1).coreTypeId(), picked.coreTypeId(),
                    "phải chọn đúng pet duy nhất còn thiếu");
        }
        // Sở hữu hết -> null (không trùng tuyệt đối)
        for (GpPetRegistry.PetDef def : pool) {
            owned.add(def.coreTypeId());
        }
        assertNull(GachaEngine.pickMissingPet(pool, owned));
    }

    @Test void registryHas60PetsInThreeBalancedTiers() {
        assertEquals(60, GpPetRegistry.count());
        assertEquals(20, GpPetRegistry.byRarity(GpPetRarity.COMMON).size());
        assertEquals(20, GpPetRegistry.byRarity(GpPetRarity.UNCOMMON).size());
        assertEquals(20, GpPetRegistry.byRarity(GpPetRarity.RARE).size());
    }

    @Test void everyPetHasVanillaMobAndAtLeastTaxStat() {
        for (GpPetRegistry.PetDef def : GpPetRegistry.all()) {
            assertTrue(def.mobEntityType().startsWith("minecraft:"),
                    "pet phải dùng mob vanilla: " + def.typeId());
            assertTrue(GpPetRegistry.byTypeId(def.typeId()).isPresent());
            boolean hasTax = def.attributes().keySet().stream()
                    .anyMatch(GpPetStatSchema.taxAttributes()::contains);
            assertTrue(hasTax, "pet " + def.typeId() + " phải có ít nhất 1 stat giảm thuế");
        }
    }
}
