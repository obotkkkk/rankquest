package com.rankquest.api.pet;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * API pet cua Core: chi luu du lieu + vong doi + event, khong rang buoc gameplay.
 *
 * <p>Module pet tuong lai chi can: dang ky {@link PetType}/{@link PetAbility}, tao pet,
 * dat pet active va lang nghe event (hoac goi {@link #triggerAbility}).</p>
 *
 * <p>Moi thao tac kiem tra quyen so huu: chi chu pet (theo UUID) moi duoc sua.</p>
 */
public interface PetService {

    // ---------- dang ky ----------

    /** Dang ky loai pet. Nem IllegalArgumentException neu id da ton tai khac dinh nghia. */
    PetType registerPetType(PetType type);

    Optional<PetType> petType(String typeId);

    Collection<PetType> petTypes();

    PetAbility registerAbility(PetAbility ability);

    Optional<PetAbility> ability(String abilityId);

    Collection<PetAbility> abilities();

    // ---------- vong doi ----------

    /**
     * Tao pet moi cho nguoi choi (pet dau tien tu dong active).
     *
     * @throws IllegalArgumentException neu type chua dang ky hoac rarity khong hop le
     */
    Pet createPet(UUID ownerUuid, String ownerName, String typeId, PetRarity rarity);

    /**
     * Tao pet moi voi attribute map san co (vd chi so/buff da random mot lan theo
     * instance). Ghi dung trong CUNG transaction tao pet - khong co khoang race,
     * khong bao gio random lan thu hai.
     */
    Pet createPet(UUID ownerUuid, String ownerName, String typeId, PetRarity rarity,
                  Map<String, String> attributes);

    /**
     * Ghi them (merge) nhieu key vao attribute cua 1 pet trong MOT lan ghi DB.
     * Value null trong map = xoa key. Chi chu so huu moi sua duoc.
     */
    boolean updatePetAttributes(UUID ownerUuid, String petId, Map<String, String> attributes);

    default Pet createPet(UUID ownerUuid, String ownerName, String typeId) {
        return createPet(ownerUuid, ownerName, typeId, null);
    }

    Optional<Pet> getPet(UUID ownerUuid, String petId);

    List<Pet> getPlayerPets(UUID ownerUuid);

    /** v1.13.7: TOÀN BỘ pet trong DB — chỉ cho tác vụ quản trị hiếm (vd clampall). */
    List<Pet> getAllPets();

    /** Pet dang active (toi da 1 moi nguoi choi). */
    Optional<Pet> getActivePet(UUID ownerUuid);

    /** Id pet dang duoc kich hoat (null neu khong co) - dung cho TaxService/Pet modifier. */
    default String activePetIdOf(UUID ownerUuid) {
        return getActivePet(ownerUuid).map(Pet::petId).orElse(null);
    }

    boolean removePet(UUID ownerUuid, String petId);

    /** Dat pet active; pet khac cua cung chu se bi tat. */
    boolean setActivePet(UUID ownerUuid, String petId);

    /** Cap nhat du lieu module tu dinh nghia (attributes/metadata). */
    boolean updatePetData(UUID ownerUuid, String petId, String key, String value);

    /** Cong kinh nghiem, tu len cap theo cau hinh Core. */
    Pet addPetExperience(UUID ownerUuid, String petId, long experience);

    int getPetLevel(UUID ownerUuid, String petId);

    /** Kich hoat ability (kiem tra so huu + cooldown) va phat event. */
    boolean triggerAbility(UUID ownerUuid, String petId, String trigger);

    // ---------- truy van ----------

    /** Cac thao tac bat dong bo (goi callback tren server thread). */
    void getPlayerPetsAsync(UUID ownerUuid, Consumer<List<Pet>> callback);

    void getActivePetAsync(UUID ownerUuid, Consumer<Optional<Pet>> callback);
}
