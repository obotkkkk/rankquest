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
        assertEquals(200, c.maxPerRarity);
        assertEquals(100.0, c.pointCardTaxPercent);
        assertTrue(c.oreMaxCount >= c.oreMinCount);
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
