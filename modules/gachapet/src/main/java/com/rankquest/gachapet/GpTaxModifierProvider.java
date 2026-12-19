package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.tax.TaxCategory;
import com.rankquest.api.tax.TaxModifier;
import com.rankquest.api.tax.TaxModifierProvider;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * TaxModifierProvider cho gachapet: đọc pet ĐANG TRANG BỊ (active + cờ equipped=1)
 * của người chơi, trả về các TaxModifier giảm thuế tương ứng.
 *
 * <p>Core tự kiểm tra: trần giảm 50%, category được phép, requiresActivePet.</p>
 */
public final class GpTaxModifierProvider implements TaxModifierProvider {

    public static final String PROVIDER_ID = "gachapet";

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public Collection<TaxModifier> getModifiers(UUID playerId) {
        if (playerId == null || !RankQuestAPI.isServiceReady()) {
            return List.of();
        }
        Pet pet;
        try {
            pet = GpOwnership.activePet(playerId);
        } catch (RuntimeException e) {
            return List.of();
        }
        if (pet == null || !"1".equals(pet.metadata().get(GpOwnership.EQUIP_FLAG))) {
            return List.of();
        }
        List<TaxModifier> modifiers = new ArrayList<>();
        addModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_INCOME_REDUCE, TaxCategory.INCOME_TAX);
        addModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE, TaxCategory.SHOP_BUY_TAX);
        addModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE, TaxCategory.SHOP_SELL_TAX);
        // Fallback chung: áp cho shop mua + bán nếu chưa có modifier riêng
        BigDecimal general = GpPetStatSchema.parsePercent(
                pet.attributes().get(GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE));
        if (general.signum() > 0) {
            modifiers.add(petModifier(pet, "tax_general_buy", TaxCategory.SHOP_BUY_TAX, general));
            modifiers.add(petModifier(pet, "tax_general_sell", TaxCategory.SHOP_SELL_TAX, general));
        }
        return modifiers;
    }

    private void addModifier(List<TaxModifier> out, Pet pet, String attrKey, String category) {
        BigDecimal value = GpPetStatSchema.parsePercent(pet.attributes().get(attrKey));
        if (value.signum() > 0 && !TaxCategory.NONE.equals(category)) {
            out.add(petModifier(pet, attrKey, category, value));
        }
    }

    private TaxModifier petModifier(Pet pet, String attrKey, String category, BigDecimal value) {
        String modifierId = "gachapet:" + pet.typeId() + ":" + attrKey;
        return TaxModifier.pet(modifierId, pet.petId(), category, value,
                Math.max(1, pet.level()));
    }
}
