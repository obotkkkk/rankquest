package com.rankquest.api.pet;

import java.util.List;
import java.util.Map;

/**
 * Du lieu mot pet (immutable). Core luu tru va tra ve; module pet quyet dinh cach choi.
 *
 * @param petId      id duy nhat
 * @param ownerUuid  UUID chu so huu
 * @param ownerName  ten chu so huu (chuan hoa)
 * @param typeId     loai pet
 * @param level      cap hien tai (>= 1)
 * @param experience kinh nghiem hien tai
 * @param rarity     do hiem
 * @param active     dang duoc kich hoat
 * @param attributes thuoc tinh rieng (module tu dinh nghia)
 * @param abilities  ability id cua pet
 * @param metadata   du lieu them cua module
 * @param createdAt  thoi diem tao (epoch millis)
 * @param updatedAt  lan cap nhat cuoi (epoch millis)
 */
public record Pet(String petId,
                  String ownerUuid,
                  String ownerName,
                  String typeId,
                  int level,
                  long experience,
                  PetRarity rarity,
                  boolean active,
                  Map<String, String> attributes,
                  List<String> abilities,
                  Map<String, String> metadata,
                  long createdAt,
                  long updatedAt) {

    public Pet {
        if (petId == null || petId.isBlank()) {
            throw new IllegalArgumentException("pet id khong duoc rong");
        }
        if (ownerUuid == null || ownerUuid.isBlank()) {
            throw new IllegalArgumentException("owner uuid khong duoc rong");
        }
        if (typeId == null || typeId.isBlank()) {
            throw new IllegalArgumentException("pet type khong duoc rong");
        }
        level = Math.max(1, level);
        experience = Math.max(0L, experience);
        rarity = rarity == null ? PetRarity.COMMON : rarity;
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        abilities = abilities == null ? List.of() : List.copyOf(abilities);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public Pet withLevel(int newLevel) {
        return new Pet(petId, ownerUuid, ownerName, typeId, newLevel, experience, rarity, active,
                attributes, abilities, metadata, createdAt, updatedAt);
    }

    public Pet withExperience(long xp) {
        return new Pet(petId, ownerUuid, ownerName, typeId, level, xp, rarity, active,
                attributes, abilities, metadata, createdAt, updatedAt);
    }

    public Pet withActive(boolean value) {
        return new Pet(petId, ownerUuid, ownerName, typeId, level, experience, rarity, value,
                attributes, abilities, metadata, createdAt, updatedAt);
    }
}
