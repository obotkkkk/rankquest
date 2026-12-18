package com.rankquest.api.tax;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/**
 * Mot hieu ung giam thue do module khac (diển hình là Pet) cung cấp.
 *
 * <p>Giảm theo <b>số thuế phải nộp</b>, không phải giảm thuế suất: thuế gốc 100.000,
 * modifier 20% -&gt; giảm 20.000 -&gt; thực nộp 80.000.</p>
 *
 * @param modifierId       id duy nhat (on dinh theo nguoi choi, vd {@code pet:wolf:bite})
 * @param category         danh muc thue duoc giam ({@link TaxCategory})
 * @param reductionPercent phan tram giam tren so thue, 0..1 (0.2 = giam 20%)
 * @param priority         so lon hon duoc uu tien truoc khi cham tran tong
 * @param source           nguon tao modifier (vd {@code pet:wolf#1234})
 * @param active           dang co hieu luc hay khong
 * @param petId            pet tao ra modifier (null neu khong phai pet)
 * @param requiresActivePet chi ap dung khi pet nay dang duoc kich hoat
 */
public record TaxModifier(String modifierId,
                          String category,
                          BigDecimal reductionPercent,
                          int priority,
                          String source,
                          boolean active,
                          String petId,
                          boolean requiresActivePet) {

    public TaxModifier {
        modifierId = modifierId == null ? "" : modifierId.trim();
        category = TaxCategory.normalize(category);
        reductionPercent = reductionPercent == null ? BigDecimal.ZERO : reductionPercent;
        source = source == null ? "" : source.trim();
        petId = petId == null || petId.isBlank() ? null : petId.trim();
        if (modifierId.isEmpty()) {
            throw new IllegalArgumentException("modifierId khong duoc rong");
        }
        if (reductionPercent.signum() < 0 || reductionPercent.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("reductionPercent phai trong khoang 0..1");
        }
    }

    /** Modifier co ban (khong gan pet). */
    public static TaxModifier of(String modifierId, String category, BigDecimal reductionPercent,
                                 int priority, String source) {
        return new TaxModifier(modifierId, category, reductionPercent, priority, source, true,
                null, false);
    }

    /** Modifier do mot pet cu the cung cap. */
    public static TaxModifier pet(String modifierId, String petId, String category,
                                  BigDecimal reductionPercent, int priority) {
        return new TaxModifier(modifierId, category, reductionPercent, priority,
                "pet:" + petId, true, petId, true);
    }

    public TaxModifier withActive(boolean value) {
        return new TaxModifier(modifierId, category, reductionPercent, priority, source, value,
                petId, requiresActivePet);
    }

    /** Giam 20% -&gt; {@code BigDecimal("0.2")}. */
    public static BigDecimal percent(double percent) {
        return BigDecimal.valueOf(percent).movePointLeft(2);
    }

    public String describe() {
        return modifierId + " (" + reductionPercent.movePointRight(2).stripTrailingZeros()
                .toPlainString() + "% - " + category + ")";
    }

    public String key() {
        return category + "|" + modifierId.toLowerCase(Locale.ROOT);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TaxModifier modifier)) {
            return false;
        }
        return Objects.equals(key(), modifier.key());
    }

    @Override
    public int hashCode() {
        return Objects.hash(key());
    }
}
