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

    // ===== v2: tỷ lệ Key thống nhất 5/4/3% cho cả ba rương =====

    @Test void keyChanceIsUniformAcrossChests() {
        GpConfig c = cfg();
        assertEquals(12.0, GachaEngine.keyChancePercent(c), 0.0001,
                "tổng tỷ lệ Key phải là 12% (5+4+3)");
    }

    @Test void keyDistributionMatches5543Percent() {
        GpConfig c = cfg();
        int common = 0;
        int uncommon = 0;
        int rare = 0;
        int keys = 0;
        int n = 100_000;
        for (int i = 0; i < n; i++) {
            if (GachaEngine.rollOutcomeType(c, "1") == GachaEngine.RewardType.KEY_PET) {
                keys++;
                GpPetRarity r = GachaEngine.rollKeyRarity(c);
                switch (r) {
                    case COMMON -> common++;
                    case UNCOMMON -> uncommon++;
                    case RARE -> rare++;
                }
            }
        }
        // Tổng Key ~12% (dung sai 1%)
        assertTrue(keys > n * 0.11 && keys < n * 0.13,
                "tổng Key phải ~12%: " + (100.0 * keys / n) + "%");
        // Trong số Key: Thường ~5/12, Trung Bình ~4/12, Thượng Cổ ~3/12
        assertTrue(common > keys * 0.35 && common < keys * 0.48,
                "Key Thường phải ~41.7% của Key: " + (100.0 * common / keys) + "%");
        assertTrue(uncommon > keys * 0.27 && uncommon < keys * 0.40,
                "Key Trung Bình phải ~33.3% của Key: " + (100.0 * uncommon / keys) + "%");
        assertTrue(rare > keys * 0.19 && rare < keys * 0.31,
                "Key Thượng Cổ phải ~25% của Key: " + (100.0 * rare / keys) + "%");
    }

    @Test void nonKeyPartKeepsRelativeRatiosWithin88Percent() {
        GpConfig c = cfg();
        // Rương 1: tương quan MỚI (v1.13 - giảm quặng, tăng rỗng/rác):
        // ThẻPoint:Quặng:Rỗng = 10:25:65 (tổng 100)
        int pc = 0;
        int ore = 0;
        int empty = 0;
        int n = 100_000;
        for (int i = 0; i < n; i++) {
            GachaEngine.RewardType t = GachaEngine.rollOutcomeType(c, "1");
            switch (t) {
                case POINT_CARD -> pc++;
                case ORE -> ore++;
                case EMPTY -> empty++;
                default -> {
                }
            }
        }
        int nonKey = pc + ore + empty;
        // Phần không-Key chiếm ~88% tổng
        assertTrue(nonKey > n * 0.87 && nonKey < n * 0.89,
                "phần không-Key phải ~88%: " + (100.0 * nonKey / n) + "%");
        // Tương quan mới: pc:ore:empty = 10:25:65
        double pcPct = 100.0 * pc / nonKey;
        double orePct = 100.0 * ore / nonKey;
        double emptyPct = 100.0 * empty / nonKey;
        assertTrue(Math.abs(pcPct - 10.0) < 1.0, "Thẻ Point: " + pcPct);
        assertTrue(Math.abs(orePct - 25.0) < 1.0, "Quặng: " + orePct);
        assertTrue(Math.abs(emptyPct - 65.0) < 1.0, "Rỗng: " + emptyPct);
    }

    @Test void petSuccessRatesSeparatePerKeyRarity() {
        GpConfig c = cfg();
        assertTrue(GachaEngine.petSuccessPercent(c, GpPetRarity.COMMON)
                > GachaEngine.petSuccessPercent(c, GpPetRarity.UNCOMMON),
                "Key Thường phải dễ nhận pet hơn Key Trung Bình");
        assertTrue(GachaEngine.petSuccessPercent(c, GpPetRarity.UNCOMMON)
                > GachaEngine.petSuccessPercent(c, GpPetRarity.RARE),
                "Key Trung Bình phải dễ nhận pet hơn Key Thượng Cổ");
        // Thống kê: 40% cho Key Thường (v1.13.2 tăng tỉ lệ ra pet, dung sai 4%)
        int won = 0;
        int n = 20_000;
        for (int i = 0; i < n; i++) {
            if (GachaEngine.rollPetSuccess(c, GpPetRarity.COMMON)) {
                won++;
            }
        }
        assertTrue(won > n * 0.36 && won < n * 0.44,
                "tỷ lệ nhận pet Key Thường phải ~40%: " + (100.0 * won / n) + "%");
    }

    @Test void oldKeyWeightsNoLongerDriveKeyChance() {
        GpConfig c = cfg();
        // Trọng số cũ 60/30/10 không còn được dùng làm tỷ lệ Key - dù sửa cũng không đổi xác suất
        c.keyCommonWeight = 100;
        c.keyUncommonWeight = 0;
        c.keyRareWeight = 0;
        assertEquals(12.0, GachaEngine.keyChancePercent(c), 0.0001);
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
