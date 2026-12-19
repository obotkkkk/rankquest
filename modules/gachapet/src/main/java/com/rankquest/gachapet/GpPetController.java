package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Pet đi theo chủ bằng **mob vanilla** (server-only mod - client vanilla render được).
 *
 * <p>Hành vi (spec I):</p>
 * <ul>
 *   <li><b>Bất tử:</b> invulnerable + không nhận sát thương (dọn tick health).</li>
 *   <li><b>Không va chạm:</b> NoAI - không đẩy người chơi, không cản đào block.</li>
 *   <li><b>Đi theo:</b> bay lượn sau lưng chủ, teleport về khi chủ đi quá xa.</li>
 * </ul>
 */
public final class GpPetController {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** NBT tag đánh dấu entity là pet (để dọn dẹp + tránh bị coi là mob thường). */
    public static final String TAG_PET_ID = "rankquest_gachapet";
    /** Khoảng cách teleport (blocks). */
    private static final double TELEPORT_DISTANCE_SQ = 48.0 * 48.0;
    /** Khoảng cách giữ thân (blocks) khi bay theo. */
    private static final double FOLLOW_DISTANCE = 2.5;
    /** Chu kỳ cập nhật (ticks). */
    private static final int TICK_PERIOD = 10;

    /** ownerUuid -> entity id đang là pet. */
    private static final Map<UUID, Integer> ACTIVE = new HashMap<>();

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
            CompoundTag marker = new CompoundTag();
            marker.putString(TAG_PET_ID, def.typeId());
            mob.setPersistenceRequired();
            mob.addTag(TAG_PET_ID);
            level.addFreshEntity(mob);
            ACTIVE.put(player.getUUID(), mob.getId());
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] không sinh được pet {}: {}", def.typeId(), e.toString());
        }
    }

    public static void despawn(UUID ownerId) {
        Integer entityId = ACTIVE.remove(ownerId);
        if (entityId == null) {
            return;
        }
        MinecraftServer server = RankQuestAPI.server();
        if (server == null) {
            return;
        }
        Entity entity = findEntity(server, entityId);
        if (entity != null) {
            entity.discard();
        }
    }

    /** Tick: bay theo chủ + teleport khi quá xa + giữ bất tử. Chạy mỗi TICK_PERIOD ticks. */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % TICK_PERIOD != 0) {
            return;
        }
        Iterator<Map.Entry<UUID, Integer>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Integer> entry = iterator.next();
            ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
            if (owner == null) {
                // Offline: dọn pet (relog sẽ sinh lại)
                removeEntity(server, entry.getValue());
                iterator.remove();
                continue;
            }
            GpPetRegistry.PetDef def = GpOwnership.equippedPetDef(owner.getUUID());
            if (def == null) {
                // Đã tháo pet
                removeEntity(server, entry.getValue());
                iterator.remove();
                continue;
            }
            Entity entity = findEntity(server, entry.getValue());
            if (entity == null || entity.isRemoved()) {
                // Entity mất (crash/restart) - sinh lại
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

    private static double offsetBehind(ServerPlayer owner) {
        return Math.cos(Math.toRadians(owner.getYRot())) * FOLLOW_DISTANCE;
    }

    private static Entity findEntity(MinecraftServer server, int entityId) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(entityId);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    private static void removeEntity(MinecraftServer server, int entityId) {
        Entity entity = findEntity(server, entityId);
        if (entity != null) {
            entity.discard();
        }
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
        ACTIVE.clear();
    }
}
