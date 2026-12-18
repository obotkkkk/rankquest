package com.rankquest;

import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.pet.Pet;
import com.rankquest.api.pet.PetAbility;
import com.rankquest.api.pet.PetRarity;
import com.rankquest.api.pet.PetType;
import com.rankquest.db.DatabaseManager;
import com.rankquest.event.SimpleEventBus;
import com.rankquest.pet.CorePetService;
import com.rankquest.pet.PetConfig;
import com.rankquest.scheduler.SchedulerManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test PetService: dang ky type/ability, tao pet, quyen so huu, active, XP, luu/tai. */
class PetServiceTest {

    private static final UUID JOK = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();

    private record Env(DatabaseManager db, SimpleEventBus events, CorePetService pets) {
    }

    private static Env env(Path dir) {
        DatabaseManager db = new DatabaseManager(dir);
        db.init();
        SimpleEventBus events = new SimpleEventBus();
        PetConfig config = new PetConfig();
        config.max_level = 10;
        config.xp_base = 100;
        config.xp_growth = 1.0;
        config.max_pets_per_player = 5;
        config.normalize();
        CorePetService pets = new CorePetService(db, events, new SchedulerManager(db), config);
        return new Env(db, events, pets);
    }

    private static PetType wolf() {
        return new PetType("wolf", "Sói", PetRarity.RARE, 10, List.of("bite"));
    }

    @Test
    void registerTypesAndAbilities(@TempDir Path dir) {
        Env env = env(dir);
        PetType type = env.pets().registerPetType(wolf());
        assertEquals("wolf", type.id());
        assertTrue(env.pets().petType("wolf").isPresent());
        assertEquals(1, env.pets().petTypes().size());

        // dang ky trung dinh nghia khac -> loi
        assertThrows(IllegalArgumentException.class, () -> env.pets().registerPetType(
                new PetType("wolf", "Sói khác", PetRarity.COMMON, 5, List.of())));

        PetAbility ability = new PetAbility() {
            @Override
            public String id() {
                return "bite";
            }

            @Override
            public int cooldownSeconds() {
                return 5;
            }
        };
        assertEquals("bite", env.pets().registerAbility(ability).id());
        assertTrue(env.pets().ability("bite").isPresent());
        env.db().close();
    }

    @Test
    void createPetValidatesOwnershipAndFirstPetIsActive(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());

        Pet first = env.pets().createPet(JOK, "Jok", "wolf", null);
        assertNotNull(first.petId());
        assertEquals(1, first.level());
        assertTrue(first.active(), "pet dau tien phai active");
        assertEquals(PetRarity.RARE, first.rarity(), "lay rarity mac dinh cua type");

        Pet second = env.pets().createPet(JOK, "Jok", "wolf", PetRarity.EPIC);
        assertFalse(second.active());
        assertEquals(PetRarity.EPIC, second.rarity());

        assertEquals(2, env.pets().getPlayerPets(JOK).size());
        assertEquals(first.petId(), env.pets().getActivePet(JOK).orElseThrow().petId());

        // nguoi khac khong doc duoc pet
        assertTrue(env.pets().getPet(OTHER, first.petId()).isEmpty());
        assertFalse(env.pets().updatePetData(OTHER, first.petId(), "color", "blue"));
        assertFalse(env.pets().removePet(OTHER, first.petId()));
        assertFalse(env.pets().setActivePet(OTHER, first.petId()));

        // type chua dang ky -> loi
        assertThrows(IllegalArgumentException.class,
                () -> env.pets().createPet(JOK, "Jok", "dragon", null));
        env.db().close();
    }

    @Test
    void setActivePetSwitchesExactlyOne(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        Pet first = env.pets().createPet(JOK, "Jok", "wolf", null);
        Pet second = env.pets().createPet(JOK, "Jok", "wolf", null);

        AtomicInteger activated = new AtomicInteger();
        env.events().subscribe(CoreEvents.PetActivatedEvent.class, event -> activated.incrementAndGet());

        assertTrue(env.pets().setActivePet(JOK, second.petId()));
        assertEquals(1, activated.get());
        assertEquals(second.petId(), env.pets().getActivePet(JOK).orElseThrow().petId());
        assertFalse(env.pets().getPet(JOK, first.petId()).orElseThrow().active());
        long activeCount = env.pets().getPlayerPets(JOK).stream().filter(Pet::active).count();
        assertEquals(1, activeCount, "chi duoc 1 pet active");
        env.db().close();
    }

    @Test
    void updatePetDataAndExperienceLevelUp(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        Pet pet = env.pets().createPet(JOK, "Jok", "wolf", null);

        AtomicInteger created = new AtomicInteger();
        AtomicInteger levelUps = new AtomicInteger();
        env.events().subscribe(CoreEvents.PetCreatedEvent.class, event -> created.incrementAndGet());
        env.events().subscribe(CoreEvents.PetLevelUpEvent.class, event -> {
            levelUps.incrementAndGet();
            assertEquals(1, event.fromLevel());
            assertEquals(3, event.toLevel());
        });

        // tao lai de nhan event
        env.pets().createPet(JOK, "Jok", "wolf", null);
        assertEquals(1, created.get());

        assertTrue(env.pets().updatePetData(JOK, pet.petId(), "color", "blue"));
        assertEquals("blue", env.pets().getPet(JOK, pet.petId()).orElseThrow()
                .attributes().get("color"));

        Pet leveled = env.pets().addPetExperience(JOK, pet.petId(), 250);
        assertNotNull(leveled);
        assertEquals(3, leveled.level(), "100 XP len cap 2, 100 XP nua len cap 3");
        assertEquals(250, leveled.experience());
        assertEquals(3, env.pets().getPetLevel(JOK, pet.petId()));
        assertEquals(1, levelUps.get());
        env.db().close();
    }

    @Test
    void abilityTriggerNeedsActivePetAndRespectsCooldown(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        env.pets().registerAbility(new PetAbility() {
            @Override
            public String id() {
                return "bite";
            }

            @Override
            public int cooldownSeconds() {
                return 60;
            }
        });
        Pet pet = env.pets().createPet(JOK, "Jok", "wolf", null);
        AtomicInteger triggered = new AtomicInteger();
        env.events().subscribe(CoreEvents.PetAbilityTriggeredEvent.class,
                event -> triggered.incrementAndGet());

        assertTrue(env.pets().triggerAbility(JOK, pet.petId(), "bite"));
        assertEquals(1, triggered.get());
        assertFalse(env.pets().triggerAbility(JOK, pet.petId(), "bite"), "dang cooldown");
        assertEquals(1, triggered.get());

        // ability chua dang ky -> false
        assertFalse(env.pets().triggerAbility(JOK, pet.petId(), "khong_co"));

        // pet khong ton tai / khong phai chu -> false
        assertFalse(env.pets().triggerAbility(OTHER, pet.petId(), "bite"));
        env.pets().clearCooldowns();
        assertTrue(env.pets().triggerAbility(JOK, pet.petId(), "bite"));
        env.db().close();
    }

    @Test
    void removePetFiresEventAndPersists(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        Pet pet = env.pets().createPet(JOK, "Jok", "wolf", null);
        AtomicInteger removed = new AtomicInteger();
        env.events().subscribe(CoreEvents.PetRemovedEvent.class, event -> removed.incrementAndGet());

        assertTrue(env.pets().removePet(JOK, pet.petId()));
        assertEquals(1, removed.get());
        assertTrue(env.pets().getPet(JOK, pet.petId()).isEmpty());
        assertFalse(env.pets().removePet(JOK, pet.petId()), "xoa lan 2 phai false");
        env.db().close();
    }

    @Test
    void petDataSurvivesServiceRestart(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        Pet pet = env.pets().createPet(JOK, "Jok", "wolf", null);
        env.pets().addPetExperience(JOK, pet.petId(), 150);
        env.pets().updatePetData(JOK, pet.petId(), "nickname", "Sói Con");

        // "restart": service moi tren cung DB
        CorePetService restarted = new CorePetService(env.db(), new SimpleEventBus(),
                new SchedulerManager(env.db()), env.pets().config());
        restarted.registerPetType(wolf());
        Optional<Pet> reloaded = restarted.getPet(JOK, pet.petId());
        assertTrue(reloaded.isPresent());
        assertEquals(2, reloaded.get().level());
        assertEquals(150, reloaded.get().experience());
        assertEquals("Sói Con", reloaded.get().attributes().get("nickname"));
        assertEquals(pet.petId(), restarted.getActivePet(JOK).orElseThrow().petId());
        env.db().close();
    }

    @Test
    void maxPetsPerPlayerIsEnforced(@TempDir Path dir) {
        Env env = env(dir);
        env.pets().registerPetType(wolf());
        PetConfig config = env.pets().config();
        config.max_pets_per_player = 1;
        config.normalize();
        env.pets().createPet(JOK, "Jok", "wolf", null);
        assertThrows(IllegalStateException.class,
                () -> env.pets().createPet(JOK, "Jok", "wolf", null));
        env.db().close();
    }
}
