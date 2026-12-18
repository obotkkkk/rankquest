package com.rankquest.api.pet;

/**
 * Ability cua pet do module pet dang ky. Core khong biet cach thuc thi;
 * module nhan event {@code PetAbilityTriggeredEvent} hoac tu goi
 * {@link PetService#triggerAbility}.
 */
public interface PetAbility {

    String id();

    default String displayName() {
        return id();
    }

    /** Thoi gian hoi (giay) ma Core dung de chan spam trigger. 0 = khong gioi han. */
    default int cooldownSeconds() {
        return 0;
    }
}
