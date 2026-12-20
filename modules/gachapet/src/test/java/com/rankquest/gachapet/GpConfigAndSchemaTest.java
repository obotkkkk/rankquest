package com.rankquest.gachapet;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GpConfigAndSchemaTest {

    @Test void normalizeClampsBadValues() {
        GpConfig c = new GpConfig();
        c.chest1Price = -5;
        c.maxPerRarity = 9999;
        c.pointCardTaxPercent = 500;
        c.oreMinCount = 50;
        c.oreMaxCount = 10;
        c.normalize();
        assertEquals(1, c.chest1Price);
        // v3: bỏ trần cứng 200 - admin được thêm hàng trăm pet/rarity;
        // giá trị lớn do admin tự đặt thì GIỮ NGUYÊN (trần mềm), 0 = không giới hạn.
        assertEquals(9999, c.maxPerRarity);
        assertEquals(100.0, c.pointCardTaxPercent);
        assertTrue(c.oreMaxCount >= c.oreMinCount);
    }

    @Test void maxPerRarityUnlimitedByDefault() {
        // v3: mặc định KHÔNG giới hạn 20 pet/rarity nữa
        GpConfig c = new GpConfig();
        c.normalize();
        assertEquals(0, c.maxPerRarity, "mặc định phải là 0 = không giới hạn");
        GpConfig c2 = new GpConfig();
        c2.maxPerRarity = -3; // giá trị rác -> 0 = không giới hạn (không bao giờ thành trần 1)
        c2.normalize();
        assertEquals(0, c2.maxPerRarity);
        GpState.set(c2);
        try {
            // rarityCapGacha: 0 = không giới hạn -> cap = kích thước pool gacha của bậc
            int pool = Math.max(1, GpPetRegistry.byRarityGacha(GpPetRarity.COMMON).size());
            assertEquals(pool, GpOwnership.rarityCapGacha(GpPetRarity.COMMON));
        } finally {
            GpState.set(new GpConfig());
        }
    }

    @Test void petRollerRollsOncePerGroup() {
        // v3: random theo nhóm - animal mặc định 0 buff, monster 1-2, boss 3-4
        GpConfig c = new GpConfig();
        c.normalize();
        var animal = GpPetRoller.roll("animal", c, new java.util.Random(1));
        assertEquals("1", animal.get(GpPetRoller.KEY_ROLLED));
        assertEquals("animal", animal.get(GpPetRoller.KEY_GROUP));
        assertEquals(0, countBuffs(animal), "nhóm A mặc định 0 buff");

        var monster = GpPetRoller.roll("monster", c, new java.util.Random(2));
        int monsterBuffs = countBuffs(monster);
        assertTrue(monsterBuffs >= 1 && monsterBuffs <= 2,
                "nhóm B phải 1-2 buff, thực tế: " + monsterBuffs);

        var boss = GpPetRoller.roll("boss", c, new java.util.Random(3));
        int bossBuffs = countBuffs(boss);
        assertTrue(bossBuffs >= 3 && bossBuffs <= 4,
                "nhóm C phải 3-4 buff, thực tế: " + bossBuffs);

        // Buff không trùng nhau (pool remove khi chọn)
        var ids = new java.util.HashSet<String>();
        for (String k : boss.keySet()) {
            if (k.startsWith("buff.")) {
                assertTrue(ids.add(k), "buff trùng: " + k);
            }
        }
        // merge giữ key của pet admin JSON (vd giảm thuế) và bỏ stat/buff cũ
        var base = java.util.Map.of(
                GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, "0.05",
                "buff.speed", "3");
        var merged = GpPetRoller.merge(base, boss);
        assertEquals("0.05", merged.get(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE),
                "attribute của pet admin phải được giữ nguyên");
        assertTrue(!"3".equals(merged.get("buff.speed")) || boss.containsKey("buff.speed"),
                "buff cũ phải được ghi đè bằng kết quả random mới");
    }

    private static int countBuffs(java.util.Map<String, String> attrs) {
        int n = 0;
        for (String k : attrs.keySet()) {
            if (k.startsWith("buff.")) {
                n++;
            }
        }
        return n;
    }

    @Test void parsePercentAcceptsBothForms() {
        assertEquals(new BigDecimal("0.0500"), GpPetStatSchema.parsePercent("0.05"));
        assertEquals(new BigDecimal("0.0500"), GpPetStatSchema.parsePercent("5"));
        assertEquals(BigDecimal.ZERO, GpPetStatSchema.parsePercent("-1"));
        assertEquals(BigDecimal.ZERO, GpPetStatSchema.parsePercent("abc"));
        assertEquals(BigDecimal.ONE, GpPetStatSchema.parsePercent("999"));
        assertEquals(BigDecimal.ZERO, GpPetStatSchema.parsePercent(null));
    }

    @Test void parsePercentCapsAtOne() {
        assertEquals(0, GpPetStatSchema.parsePercent("0.5").compareTo(new BigDecimal("0.5")));
    }

    @Test void parseIntNeverNegative() {
        assertEquals(5, GpPetStatSchema.parseInt("5"));
        assertEquals(0, GpPetStatSchema.parseInt("-3"));
        assertEquals(0, GpPetStatSchema.parseInt("x"));
        assertEquals(0, GpPetStatSchema.parseInt(null));
    }

    @Test void taxAttributesComplete() {
        List<String> attrs = GpPetStatSchema.taxAttributes();
        assertEquals(4, attrs.size());
        assertTrue(attrs.contains(GpPetStatSchema.ATTR_TAX_INCOME_REDUCE));
        assertTrue(attrs.contains(GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE));
    }

    @Test void keyLabelHasRarityName() {
        assertTrue(GachaEngine.keyLabel(GpPetRarity.RARE).toLowerCase().contains("rare"));
        assertTrue(GachaEngine.keyLabel(GpPetRarity.RARE).contains("Thượng Cổ"));
    }

    @Test void rarityParseDefaultsToCommon() {
        assertEquals(GpPetRarity.COMMON, GpPetRarity.parse(null));
        assertEquals(GpPetRarity.COMMON, GpPetRarity.parse("junk"));
        assertEquals(GpPetRarity.RARE, GpPetRarity.parse("rare"));
        assertEquals(GpPetRarity.UNCOMMON, GpPetRarity.parse("uncommon"));
    }
}
