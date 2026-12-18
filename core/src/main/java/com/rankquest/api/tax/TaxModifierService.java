package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Quan ly cac {@link TaxModifierProvider} va tinh muc giam thue hop le.
 *
 * <p>Khong co provider nao = khong giam thue, khong loi. Core khong phu thuoc class
 * cua Pet Module: Pet chi can dang ky mot provider.</p>
 */
public interface TaxModifierService {

    /** Bat/tat toan bo he thong modifier (mac dinh bat). */
    boolean enabled();

    void setEnabled(boolean value, String actor);

    /** Tran tong muc giam (0..1). Mac dinh 0.50 = khong giam qua 50% so thue. */
    BigDecimal maximumReduction();

    void setMaximumReduction(BigDecimal value, String actor);

    /** Danh muc duoc phep giam (rong = tat ca). */
    boolean categoryAllowed(String category);

    void setAllowedCategories(List<String> categories, String actor);

    /** Chi ap dung modifier cua pet dang duoc kich hoat. */
    boolean requireActivePet();

    void setRequireActivePet(boolean value, String actor);

    void registerProvider(TaxModifierProvider provider);

    void registerProvider(String providerId, TaxModifierProvider provider);

    void unregisterProvider(String providerId);

    /** Danh sach provider da dang ky (chan doan). */
    java.util.Set<String> providerIds();

    /**
     * Tinh muc giam cho mot lan thu thue.
     *
     * @return ket qua gom tong phan tram giam (da cham tran), so tien giam va nguon
     */
    Reduction reductionFor(UUID playerId, String playerName, String category, BigDecimal taxAmount);

    /** Cho phep Core/Pet noi "pet nao dang active" de kiem tra requireActivePet. */
    void setActivePetResolver(Function<UUID, String> resolver);

    /**
     * Ket qua tinh modifier.
     *
     * @param percent      tong phan tram giam thuc te (0..1, da cham tran)
     * @param amount       so tien thue duoc giam
     * @param finalTax     so thue con phai nop
     * @param sources      modifier da ap dung (theo thu tu uu tien)
     */
    record Reduction(BigDecimal percent, BigDecimal amount, BigDecimal finalTax,
                     List<TaxModifier> sources) {

        public static Reduction none(BigDecimal tax) {
            return new Reduction(BigDecimal.ZERO, BigDecimal.ZERO, tax, List.of());
        }

        public boolean applied() {
            return percent.signum() > 0 && amount.signum() > 0;
        }

        public List<String> sourceIds() {
            return sources.stream().map(TaxModifier::modifierId).toList();
        }
    }
}
