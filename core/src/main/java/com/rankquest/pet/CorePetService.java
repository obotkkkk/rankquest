package com.rankquest.pet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.pet.PetAbility;
import com.rankquest.api.pet.PetRarity;
import com.rankquest.api.pet.PetService;
import com.rankquest.api.pet.PetType;
import com.rankquest.api.scheduler.SchedulerService;
import com.rankquest.db.DatabaseManager;
import com.rankquest.storage.PetStore;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * PetService mac dinh cua Core.
 *
 * <p>Core chi quan ly du lieu + vong doi + quyen so huu + event. Module pet tuong lai
 * dang ky {@link PetType}/{@link PetAbility} va lang nghe event (hoac goi
 * {@link #triggerAbility}) - khong can sua Core.</p>
 */
public final class CorePetService implements PetService {

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private final DatabaseManager db;
    private final PetStore store;
    private final EventBus events;
    private final SchedulerService scheduler;
    private final PetConfig config;
    private final Map<String, PetType> types = new ConcurrentHashMap<>();
    private final Map<String, PetAbility> abilities = new ConcurrentHashMap<>();
    private final Map<String, Long> cooldowns = new ConcurrentHashMap<>();

    public CorePetService(DatabaseManager db, EventBus events, SchedulerService scheduler,
                          PetConfig config) {
        this.db = db;
        this.store = new PetStore(db);
        this.events = events;
        this.scheduler = scheduler;
        this.config = config == null ? PetConfig.load() : config;
        this.config.normalize();
    }

    public PetConfig config() {
        return config;
    }

    // ---------------- dang ky ----------------

    @Override
    public PetType registerPetType(PetType type) {
        if (type == null) {
            throw new IllegalArgumentException("pet type null");
        }
        PetType existing = types.putIfAbsent(type.id(), type);
        if (existing != null && !existing.equals(type)) {
            throw new IllegalArgumentException("pet type da dang ky khac dinh nghia: " + type.id());
        }
        return existing == null ? type : existing;
    }

    @Override
    public Optional<PetType> petType(String typeId) {
        return Optional.ofNullable(typeId == null ? null : types.get(typeId));
    }

    @Override
    public Collection<PetType> petTypes() {
        return List.copyOf(types.values());
    }

    @Override
    public PetAbility registerAbility(PetAbility ability) {
        if (ability == null || ability.id() == null || ability.id().isBlank()) {
            throw new IllegalArgumentException("ability khong hop le");
        }
        PetAbility existing = abilities.putIfAbsent(ability.id(), ability);
        return existing == null ? ability : existing;
    }

    @Override
    public Optional<PetAbility> ability(String abilityId) {
        return Optional.ofNullable(abilityId == null ? null : abilities.get(abilityId));
    }

    @Override
    public Collection<PetAbility> abilities() {
        return List.copyOf(abilities.values());
    }

    // ---------------- vong doi ----------------

    @Override
    public Pet createPet(UUID ownerUuid, String ownerName, String typeId, PetRarity rarity) {
        return createPet(ownerUuid, ownerName, typeId, rarity, Map.of());
    }

    @Override
    public Pet createPet(UUID ownerUuid, String ownerName, String typeId, PetRarity rarity,
                         Map<String, String> attributes) {
        if (ownerUuid == null) {
            throw new IllegalArgumentException("owner uuid khong hop le");
        }
        PetType type = types.get(typeId);
        if (type == null) {
            throw new IllegalArgumentException("pet type chua dang ky: " + typeId);
        }
        PetRarity used = rarity == null ? type.rarity() : rarity;
        String name = com.rankquest.util.NameKey.of(ownerName);
        long now = System.currentTimeMillis();
        String petId = "pet-" + UUID.randomUUID();
        Pet pet;
        try {
            pet = db.inTransaction(() -> {
                int count = store.countByOwner(db.connection(), ownerUuid.toString());
                if (config.max_pets_per_player > 0 && count >= config.max_pets_per_player) {
                    throw new IllegalStateException("Nguoi choi da co toi da "
                            + config.max_pets_per_player + " pet");
                }
                boolean active = store.activePet(db.connection(), ownerUuid.toString()).isEmpty();
                Pet created = new Pet(petId, ownerUuid.toString(), name, typeId, 1, 0L, used,
                        active, attributes == null ? Map.of() : attributes,
                        type.abilities(), Map.of(), now, now);
                store.insert(db.connection(), created);
                return created;
            });
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Khong tao duoc pet: " + e.getMessage(), e);
        }
        events.post(new CoreEvents.PetCreatedEvent(pet.petId(), pet.ownerUuid(),
                pet.ownerName(), pet.typeId(), pet.rarity().name()));
        return pet;
    }

    @Override
    public Optional<Pet> getPet(UUID ownerUuid, String petId) {
        if (ownerUuid == null || petId == null) {
            return Optional.empty();
        }
        try {
            return db.sync(() -> store.find(db.connection(), ownerUuid.toString(), petId));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    /** v1.13.7 (clampall): đọc toàn bộ pet — CHỈ cho tác vụ quản trị hiếm. */
    @Override
    public List<Pet> getAllPets() {
        try {
            return db.sync(() -> store.selectAll(db.connection()));
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong doc duoc danh sach pet: {}", e.toString());
            return List.of();
        }
    }

    public List<Pet> getPlayerPets(UUID ownerUuid) {
        if (ownerUuid == null) {
            return List.of();
        }
        try {
            return db.sync(() -> store.byOwner(db.connection(), ownerUuid.toString()));
        } catch (Exception e) {
            return List.of();
        }
    }

    @Override
    public Optional<Pet> getActivePet(UUID ownerUuid) {
        if (ownerUuid == null) {
            return Optional.empty();
        }
        try {
            return db.sync(() -> store.activePet(db.connection(), ownerUuid.toString()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    @Override
    public boolean removePet(UUID ownerUuid, String petId) {
        Optional<Pet> existing = getPet(ownerUuid, petId);
        if (existing.isEmpty()) {
            return false;
        }
        try {
            boolean deleted = db.inTransaction(() -> store.delete(db.connection(),
                    ownerUuid.toString(), petId));
            if (deleted) {
                events.post(new CoreEvents.PetRemovedEvent(petId, ownerUuid.toString(),
                        existing.get().typeId()));
            }
            return deleted;
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong xoa duoc pet {}: {}", petId, e.toString());
            return false;
        }
    }

    @Override
    public boolean setActivePet(UUID ownerUuid, String petId) {
        Optional<Pet> target = getPet(ownerUuid, petId);
        if (target.isEmpty()) {
            return false;
        }
        Optional<Pet> previous = getActivePet(ownerUuid);
        try {
            db.inTransaction(() -> {
                store.deactivateAll(db.connection(), ownerUuid.toString());
                Pet pet = target.get().withActive(true);
                store.update(db.connection(), new Pet(pet.petId(), pet.ownerUuid(), pet.ownerName(),
                        pet.typeId(), pet.level(), pet.experience(), pet.rarity(), true,
                        pet.attributes(), pet.abilities(), pet.metadata(), pet.createdAt(),
                        System.currentTimeMillis()));
                return null;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong dat duoc pet active {}: {}", petId, e.toString());
            return false;
        }
        events.post(new CoreEvents.PetActivatedEvent(petId, ownerUuid.toString(),
                previous.map(Pet::petId).orElse(null)));
        return true;
    }

    @Override
    public boolean updatePetData(UUID ownerUuid, String petId, String key, String value) {
        if (key == null || key.isBlank()) {
            return false;
        }
        Optional<Pet> existing = getPet(ownerUuid, petId);
        if (existing.isEmpty()) {
            return false;
        }
        Pet pet = existing.get();
        Map<String, String> attributes = new LinkedHashMap<>(pet.attributes());
        if (value == null) {
            attributes.remove(key);
        } else {
            attributes.put(key, value);
        }
        Pet updated = new Pet(pet.petId(), pet.ownerUuid(), pet.ownerName(), pet.typeId(), pet.level(),
                pet.experience(), pet.rarity(), pet.active(), attributes, pet.abilities(),
                pet.metadata(), pet.createdAt(), System.currentTimeMillis());
        try {
            db.sync(() -> {
                store.update(db.connection(), updated);
                return null;
            });
            return true;
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong cap nhat duoc pet {}: {}", petId, e.toString());
            return false;
        }
    }

    @Override
    public boolean updatePetAttributes(UUID ownerUuid, String petId, Map<String, String> attributes) {
        if (petId == null || attributes == null || attributes.isEmpty()) {
            return false;
        }
        Optional<Pet> existing = getPet(ownerUuid, petId);
        if (existing.isEmpty()) {
            return false;
        }
        Pet pet = existing.get();
        Map<String, String> merged = new LinkedHashMap<>(pet.attributes());
        for (Map.Entry<String, String> e : attributes.entrySet()) {
            if (e.getValue() == null) {
                merged.remove(e.getKey());
            } else {
                merged.put(e.getKey(), e.getValue());
            }
        }
        Pet updated = new Pet(pet.petId(), pet.ownerUuid(), pet.ownerName(), pet.typeId(), pet.level(),
                pet.experience(), pet.rarity(), pet.active(), merged, pet.abilities(),
                pet.metadata(), pet.createdAt(), System.currentTimeMillis());
        try {
            db.sync(() -> {
                store.update(db.connection(), updated);
                return null;
            });
            return true;
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong ghi duoc attribute pet {}: {}", petId, e.toString());
            return false;
        }
    }

    @Override
    public Pet addPetExperience(UUID ownerUuid, String petId, long experience) {
        if (experience <= 0) {
            return getPet(ownerUuid, petId).orElse(null);
        }
        Optional<Pet> existing = getPet(ownerUuid, petId);
        if (existing.isEmpty()) {
            return null;
        }
        Pet pet = existing.get();
        long newXp = pet.experience() + experience;
        int typeMax = types.containsKey(pet.typeId()) ? types.get(pet.typeId()).maxLevel()
                : config.maxLevel();
        int newLevel = config.levelForExperience(newXp, typeMax);
        Pet updated = new Pet(pet.petId(), pet.ownerUuid(), pet.ownerName(), pet.typeId(), newLevel,
                newXp, pet.rarity(), pet.active(), pet.attributes(), pet.abilities(), pet.metadata(),
                pet.createdAt(), System.currentTimeMillis());
        try {
            db.sync(() -> {
                store.update(db.connection(), updated);
                return null;
            });
        } catch (Exception e) {
            LOGGER.error("[RankQuest] khong cong XP cho pet {}: {}", petId, e.toString());
            return pet;
        }
        if (newLevel > pet.level()) {
            events.post(new CoreEvents.PetLevelUpEvent(pet.petId(), pet.ownerUuid(), pet.typeId(),
                    pet.level(), newLevel));
        }
        return updated;
    }

    @Override
    public int getPetLevel(UUID ownerUuid, String petId) {
        return getPet(ownerUuid, petId).map(Pet::level).orElse(0);
    }

    @Override
    public boolean triggerAbility(UUID ownerUuid, String petId, String trigger) {
        Optional<Pet> existing = getPet(ownerUuid, petId);
        if (existing.isEmpty()) {
            return false;
        }
        Pet pet = existing.get();
        if (!pet.active()) {
            return false;
        }
        PetAbility ability = abilities.get(trigger);
        if (ability == null) {
            LOGGER.debug("[RankQuest] ability '{}' chua dang ky - bo qua", trigger);
            return false;
        }
        String cooldownKey = pet.petId() + "|" + trigger;
        long now = System.currentTimeMillis();
        long until = cooldowns.getOrDefault(cooldownKey, 0L);
        if (until > now) {
            return false;
        }
        int seconds = Math.max(0, ability.cooldownSeconds());
        if (seconds > 0) {
            cooldowns.put(cooldownKey, now + seconds * 1000L);
        }
        events.post(new CoreEvents.PetAbilityTriggeredEvent(pet.petId(), pet.ownerUuid(),
                ability.id(), trigger));
        return true;
    }

    // ---------------- bat dong bo ----------------

    @Override
    public void getPlayerPetsAsync(UUID ownerUuid, Consumer<List<Pet>> callback) {
        if (callback == null) {
            return;
        }
        List<Pet> fallback = new ArrayList<>();
        if (ownerUuid == null || !db.isReady()) {
            callback.accept(fallback);
            return;
        }
        db.async("core.pet.list", () -> {
            List<Pet> pets;
            try {
                pets = store.byOwner(db.connection(), ownerUuid.toString());
            } catch (Exception e) {
                pets = List.of();
            }
            List<Pet> result = pets;
            scheduler.onServerThread(() -> callback.accept(result));
        });
    }

    @Override
    public void getActivePetAsync(UUID ownerUuid, Consumer<Optional<Pet>> callback) {
        if (callback == null) {
            return;
        }
        if (ownerUuid == null || !db.isReady()) {
            callback.accept(Optional.empty());
            return;
        }
        db.async("core.pet.active", () -> {
            Optional<Pet> pet;
            try {
                pet = store.activePet(db.connection(), ownerUuid.toString());
            } catch (Exception e) {
                pet = Optional.empty();
            }
            Optional<Pet> result = pet;
            scheduler.onServerThread(() -> callback.accept(result));
        });
    }

    /** Pet dang active cua nguoi choi online (tien ich cho module gameplay). */
    public static Optional<Pet> activePetOf(ServerPlayer player) {
        if (player == null) {
            return Optional.empty();
        }
        PetService service = RankQuestAPI.isReady() ? RankQuestAPI.pets() : null;
        if (service == null) {
            return Optional.empty();
        }
        return service.getActivePet(player.getUUID());
    }

    /** Goi tu Core moi tick de reset cooldown da het han (tranh map phinh). */
    public void pruneCooldowns() {
        long now = System.currentTimeMillis();
        cooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    /** Dung trong test. */
    public void clearCooldowns() {
        cooldowns.clear();
    }
}
