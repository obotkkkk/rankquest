package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Pet đi theo chủ bằng **mob vanilla** (server-only mod - client vanilla render được).
 *
 * <p>Hành vi (spec I):</p>
 * <ul>
 *   <li><b>Bất tử:</b> invulnerable (mob.setInvulnerable).</li>
 *   <li><b>Không va chạm:</b> NoAI - không đẩy người chơi, không cản đào block.</li>
 *   <li><b>Đi theo:</b> bay lượn sau lưng chủ, teleport về khi chủ đi quá xa.</li>
 * </ul>
 *
 * <p><b>Tối ưu RAM/CPU:</b> giữ {@link WeakReference} tới entity thay vì scan toàn bộ
 * entity trong mọi world mỗi tick (Level.getEntity là quét tuyến tính O(số entity) —
 * với server đông sẽ đốt CPU + sinh garbage mỗi chu kỳ). Scan fallback chỉ chạy khi
 * reference đã chết (crash/restart/chunk unload).</p>
 */
public final class GpPetController {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** NBT tag đánh dấu entity là pet (để dọn dẹp + tránh bị coi là mob thường). */
    public static final String TAG_PET_ID = "rankquest_gachapet";
    /** Khoảng cách teleport (blocks). */
    private static final double TELEPORT_DISTANCE_SQ = 48.0 * 48.0;
    /** Khoảng cách giữ thân (blocks) khi bay theo. */
    private static final double FOLLOW_DISTANCE = 2.5;
    /** Chu kỳ cập nhật vị trí (ticks) - 10 tick = 0.5s, đủ mượt cho di chuyển chậm. */
    private static final int TICK_PERIOD = 10;

    /** Trạng thái pet của 1 người chơi: entity reference + level (tránh scan mọi world). */
    private static final class PetRef {
        final WeakReference<Entity> entity;
        final WeakReference<ServerLevel> level;

        PetRef(Entity entity, ServerLevel level) {
            this.entity = new WeakReference<>(entity);
            this.level = new WeakReference<>(level);
        }

        Entity get() {
            Entity e = entity.get();
            if (e == null || e.isRemoved()) {
                return null;
            }
            ServerLevel known = level.get();
            // Chỉ tra level đã biết - KHÔNG scan mọi world mỗi tick
            if (known != null && known.getEntity(e.getId()) == e) {
                return e;
            }
            return null;
        }
    }

    /** ownerUuid -> pet state. */
    private static final Map<UUID, PetRef> ACTIVE = new HashMap<>();

    private GpPetController() {
    }

    /** Sinh pet vanilla theo PetDef cho player. */
    public static void spawn(ServerPlayer player, GpPetRegistry.PetDef def) {
        despawn(player.getUUID());
        if (player == null || def == null) {
            return;
        }
        try {
            if (!(player.level() instanceof ServerLevel level)) {
                return;
            }
            EntityType<?> type = entityTypeOf(def.mobEntityType());
            Entity entity = type.create(level, EntitySpawnReason.COMMAND);
            if (!(entity instanceof Mob mob)) {
                return;
            }
            Vec3 pos = player.position();
            mob.snapTo(pos.x - 1.0, pos.y + 0.5, pos.z, player.getYRot(), 0.0f);
            mob.setCustomName(Component.literal(def.label()
                    + " §7(của §f" + player.getName().getString() + "§7)"));
            mob.setCustomNameVisible(true);
            mob.setNoAi(true);              // không va chạm AI, không đẩy player
            mob.setInvulnerable(true);      // bất tử
            mob.setPersistenceRequired();   // không despawn
            mob.setSilent(true);
            mob.addTag(TAG_PET_ID);
            level.addFreshEntity(mob);
            ACTIVE.put(player.getUUID(), new PetRef(mob, level));
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] không sinh được pet {}: {}", def.typeId(), e.toString());
        }
    }

    public static void despawn(UUID ownerId) {
        PetRef ref = ACTIVE.remove(ownerId);
        if (ref == null) {
            return;
        }
        Entity entity = ref.get();
        if (entity != null) {
            entity.discard();
        }
    }

    /** Tick: bay theo chủ + teleport khi quá xa. Chạy mỗi TICK_PERIOD ticks. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % TICK_PERIOD != 0 || ACTIVE.isEmpty()) {
            return; // không có pet -> chi phí = 1 lần check map rỗng
        }
        Iterator<Map.Entry<UUID, PetRef>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, PetRef> entry = iterator.next();
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
            if (owner == null) {
                // Offline: dọn pet (relog sẽ sinh lại)
                discardQuietly(entry.getValue());
                iterator.remove();
                continue;
            }
            GpPetRegistry.PetDef def = GpOwnership.equippedPetDef(owner.getUUID());
            if (def == null) {
                // Đã tháo pet
                discardQuietly(entry.getValue());
                iterator.remove();
                continue;
            }
            Entity entity = entry.getValue().get();
            if (entity == null) {
                // Entity mất (crash/restart/chunk unload) - sinh lại
                spawn(owner, def);
                continue;
            }
            // Đổi dimension: remove + respawn ở level mới
            if (!(owner.level() instanceof ServerLevel ownerLevel) || entity.level() != ownerLevel) {
                entity.discard();
                spawn(owner, def);
                continue;
            }
            follow(owner, entity);
        }
    }

    private static void follow(ServerPlayer owner, Entity pet) {
        Vec3 target = owner.position();
        Vec3 petPos = pet.position();
        double distSq = petPos.distanceToSqr(target);
        if (distSq > TELEPORT_DISTANCE_SQ) {
            // Quá xa: teleport về sau lưng chủ
            pet.snapTo(target.x - offsetBehind(owner), target.y + 0.5, target.z,
                    owner.getYRot(), 0.0f);
            if (owner.level() instanceof ServerLevel ownerLevel) {
                ownerLevel.sendParticles(ParticleTypes.PORTAL,
                        petPos.x, petPos.y + 1.0, petPos.z, 12, 0.3, 0.5, 0.3, 0.05);
            }
            return;
        }
        // Bay lượn tới điểm sau lưng chủ (NoAI nên tự set vị trí)
        if (distSq > FOLLOW_DISTANCE * FOLLOW_DISTANCE) {
            Vec3 dir = target.subtract(petPos).normalize().scale(0.35);
            pet.setPos(petPos.add(dir));
            pet.setYRot(owner.getYRot());
        } else {
            pet.setYRot(owner.getYRot());
        }
    }

    private static void discardQuietly(PetRef ref) {
        Entity entity = ref.get();
        if (entity != null) {
            entity.discard();
        }
    }

    private static double offsetBehind(ServerPlayer owner) {
        return Math.cos(Math.toRadians(owner.getYRot())) * FOLLOW_DISTANCE;
    }

    /** EntityType từ string "minecraft:wolf" - fallback CHICKEN nếu sai tên. */
    public static EntityType<?> entityTypeOf(String id) {
        try {
            return EntityType.byString(id).orElse(EntityType.CHICKEN);
        } catch (RuntimeException e) {
            return EntityType.CHICKEN;
        }
    }

    /** Cleanup khi server stopping. */
    public static void clearAll() {
        for (PetRef ref : ACTIVE.values()) {
            discardQuietly(ref);
        }
        ACTIVE.clear();
    }
}
