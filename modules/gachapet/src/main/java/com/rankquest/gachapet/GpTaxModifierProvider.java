package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.tax.TaxModifier;
import com.rankquest.api.tax.TaxModifierProvider;
import com.rankquest.api.tax.TaxCategory;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * {@code TaxModifierProvider} cho gachapet – đọc attribute của pet đang active
 * trên mỗi người chơi và trả về các {@link TaxModifier} tương ứng.
 *
 * <p>Core sẽ tự động kiểm tra pet phải là active (requiresActivePet=true)
 * và giới hạn maximum reduction theo config của Core.</p>
 */
public final class GpTaxModifierProvider implements TaxModifierProvider {

    public static final String PROVIDER_ID = "gachapet";

    /** ID duy nhất cho provider (dùng để đăng ký). */
    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    /**
     * Lấy danh sách modifier dựa trên pet đang active của người chơi.
     * Nếu không có pet active → trả về danh sách rỗng (không giảm thuế).
     */
    @Override
    public Collection<TaxModifier> getModifiers(UUID playerId) {
        if (playerId == null) {
            return List.of();
        }
        // Tìm pet service từ RankQuest API
        var petService = RankQuestAPI.isServiceReady() ? RankQuestAPI.pets() : null;
        if (petService == null) {
            return List.of();
        }
        // Lấy pet đang active
        var activePet = petService.getActivePet(playerId);
        if (activePet.isEmpty()) {
            return List.of();
        }
        var pet = activePet.get();
        // Đọc attributes từ pet
        Map<String, String> attrs = pet.attributes();
        if (attrs.isEmpty()) {
            return List.of();
        }
        // Tạo modifiers từ các attribute tax-reduce
        List<TaxModifier> modifiers = new ArrayList<>();
        addTaxModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_INCOME_REDUCE,
                TaxCategory.INCOME_TAX);
        addTaxModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_SHOP_BUY_REDUCE,
                TaxCategory.SHOP_BUY_TAX);
        addTaxModifier(modifiers, pet, GpPetStatSchema.ATTR_TAX_SHOP_SELL_REDUCE,
                TaxCategory.SHOP_SELL_TAX);
        // Fallback: nếu có general reduce thì áp dụng cho cả 3 category
        BigDecimal generalReduce = parsePercent(attrs.get(GpPetStatSchema.ATTR_TAX_GENERAL_REDUCE));
        if (generalReduce.signum() > 0) {
            addGenericModifier(modifiers, pet, generalReduce);
        }
        return modifiers;
    }

    private void addTaxModifier(List<TaxModifier> out, Pet pet, String attrKey, String category) {
        String raw = pet.attributes().get(attrKey);
        BigDecimal val = GpPetStatSchema.parsePercent(raw);
        if (val.signum() > 0 && !TaxCategory.NONE.equals(category)) {
            String modId = "pet:" + pet.petId() + ":" + sanitize(attrKey);
            out.add(TaxModifier.pet(modId, pet.petId(), category, val, pet.level()));
        }
    }

    /** Modifier fallback áp dụng cho tất cả category còn lại (ngoại trừ income_tax). */
    private void addGenericModifier(List<TaxModifier> out, Pet pet, BigDecimal reduce) {
        if (reduce.signum() <= 0) return;
        String baseModId = "pet:" + pet.petId() + ":tax_general";
        // Áp dụng cho SHOP_BUY và SHOP_SELL (nếu chưa có modifier cụ thể)
        out.add(TaxModifier.pet(baseModId + ":shop_buy", pet.petId(), TaxCategory.SHOP_BUY, reduce, pet.level()));
        out.add(TaxModifier.pet(baseModId + ":shop_sell", pet.petId(), TaxCategory.SHOP_SELL, reduce, pet.level()));
    }

    private BigDecimal parsePercent(String raw) {
        try {
            BigDecimal val = new BigDecimal(raw.trim());
            return val.max(BigDecimal.ZERO).min(BigDecimal.ONE);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private String sanitize(String key) {
        if (key == null) return "unknown";
        return key.replace("_", "").substring(0, Math.min(key.length(), 20));
    }
}
