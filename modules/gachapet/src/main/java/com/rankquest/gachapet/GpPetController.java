package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.pet.Pet;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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

    /** v3: entity này có phải pet đang triệu hồi của owner không (cho Thẻ đổi tên). */
    public static boolean isOwnedBy(Entity entity, UUID ownerId) {
        return entity != null && ownerId != null
                && ownerId.equals(ENTITY_OWNER.get(entity.getUUID()));
    }

    /**
     * v3.1 FIX "rồng ender không cưỡi được": hitbox rồng chia thành nhiều PHẦN
     * (đầu/cổ/thân/đuôi là EnderDragonPart - KHÔNG phải Mob, không mang tag pet) nên
     * click trúng phần bị filter chặn. Hàm này resolve: part -> thân rồng (parentMob).
     */
    public static Mob resolveMob(Entity hit) {
        if (hit instanceof Mob mob) {
            return mob;
        }
        if (hit instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragonPart part) {
            return part.parentMob;
        }
        return null;
    }
    /** Tag ghi chủ sở hữu trên entity (giữ qua restart vì mob được lưu xuống world). */
    public static final String TAG_PET_OWNER = "rankquest_gachapet_owner:";
    /** entity UUID -> owner UUID - dùng cho per-viewer visibility (mixin tracking). */
    private static final Map<UUID, UUID> ENTITY_OWNER = new HashMap<>();
    /** Khoảng cách teleport (blocks). */
    private static final double TELEPORT_DISTANCE_SQ = 48.0 * 48.0;
    /** Khoảng cách teleport (blocks, khong binh phuong - dung voi length()). */
    private static final double TELEPORT_DISTANCE = 48.0;
    /** Khoảng cách giữ thân (blocks) khi bay theo. */
    private static final double FOLLOW_DISTANCE = 2.5;
    /** Chu kỳ cập nhật vị trí (ticks) - 10 tick = 0.5s cho bảo trì; di chuyển chạy mỗi tick. */
    private static final int TICK_PERIOD = 10;
    /** Trọng lực mô phỏng mỗi tick (khoảng bằng vanilla ~0.08). */
    private static final double GRAVITY = 0.08;
    /** Trần tốc độ rơi (blocks/tick). */
    private static final double MAX_FALL = 1.0;

    /** Trạng thái pet của 1 người chơi: entity reference + level + vận tốc rơi hiện tại. */
    private static final class PetRef {
        final WeakReference<Entity> entity;
        final WeakReference<ServerLevel> level;
        /** Vận tốc dọc mô phỏng (đi bộ tự nhiên có trọng lực). */
        double vy;
        /** Vị trí chủ lần trước - để biết chủ có DI CHUYỂN không (xoay camera không tính). */
        double lastOwnerX = Double.NaN;
        double lastOwnerZ = Double.NaN;
        /** Pet biết bay (config flyingMobs) - bay lượn, không đi bộ dưới đất. */
        boolean flying;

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

    /** ownerUuid -> pet state. ConcurrentHashMap: an toàn khi spawn/despawn trong lúc iterate. */
    private static final Map<UUID, PetRef> ACTIVE = new ConcurrentHashMap<>();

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
            // v3: tên tuỳ chỉnh (Thẻ đổi tên Pet) lưu theo UUID pet - ưu tiên hơn tên JSON
            String shown = def.label();
            Pet activePet = GpOwnership.activePet(player.getUUID());
            if (activePet != null && activePet.typeId().equals(def.coreTypeId())) {
                String custom = activePet.attributes().get(GpPetRoller.KEY_CUSTOM_NAME);
                if (custom != null && !custom.isBlank()) {
                    shown = custom;
                }
            }
            mob.setCustomName(Component.literal(shown
                    + " §7(của §f" + player.getName().getString() + "§7)"));
            mob.setCustomNameVisible(true);
            mob.setNoAi(true);              // không va chạm AI, không đẩy player
            mob.setInvulnerable(true);      // bất tử
            mob.setPersistenceRequired();   // không despawn
            mob.setSilent(true);
            // Thu nhỏ pet về đúng chiều cao config (mặc định 0.9 block ≈ nửa player 1.8)
            applyScale(mob);
            mob.addTag(TAG_PET_ID);
            mob.addTag(TAG_PET_OWNER + player.getUUID());
            // Dọn pet CŨ cùng chủ trong vùng gần (entity pet là mob vanilla được lưu world -
            // sau restart có thể còn nằm trong chunk, tránh sinh trùng lặp)
            for (Entity old : level.getEntitiesOfClass(Entity.class,
                    mob.getBoundingBox().inflate(64.0),
                    e -> e != mob && !e.isRemoved()
                            && e.getTags().contains(TAG_PET_OWNER + player.getUUID()))) {
                ENTITY_OWNER.remove(old.getUUID());
                old.discard();
            }
            level.addFreshEntity(mob);
            ENTITY_OWNER.put(mob.getUUID(), player.getUUID());
            // Trang bị hiển thị trên mô hình pet (config JSON, không đổi hitbox/AI/UUID)
            GpPetEquipment.apply(mob, def);
            PetRef ref = new PetRef(mob, level);
            // Pet biết bay (bee, parrot, allay, ghast...) -> bay lượn, không đi bộ dưới đất
            ref.flying = isFlyingMob(def.mobEntityType());
            mob.setNoGravity(ref.flying);
            ACTIVE.put(player.getUUID(), ref);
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
            ENTITY_OWNER.remove(entity.getUUID());
            entity.discard();
        }
    }

    /**
     * NÚT ẨN PET (chỉ hình ảnh): thu hồi entity + đánh dấu ẩn (theo UUID, lưu DB).
     * Buff/attribute/dữ liệu pet GIỮ NGUYÊN - đây chỉ là phần hiển thị. Không xóa dữ liệu,
     * không unequip: bấm Hiện Pet sẽ sinh lại đúng pet đang trang bị (kèm trang bị config).
     *
     * <p>Cơ chế này KHÔNG phụ thuộc mixin/packet (mixin tracking bị xung đột bởi các mod
     * tối ưu như Lithium trên server thật) -> hoạt động chắc chắn mọi môi trường.</p>
     */
    public static void hidePet(UUID ownerId) {
        GpVisibilitySettings.setVisible(ownerId, false);
        despawn(ownerId); // thu hồi entity - tick sẽ KHÔNG sinh lại khi đang ẩn
        LOGGER.debug("[GachaPet] pet cua {} da an (chi hien thi).", ownerId);
    }

    /** NÚT HIỆN PET: bỏ cờ ẩn + sinh lại đúng pet đang trang bị (nếu có). */
    public static void showPet(UUID ownerId) {
        GpVisibilitySettings.setVisible(ownerId, true);
        GpOwnership.refreshAsync(ownerId, () -> {
            var server = com.rankquest.api.RankQuestAPI.server();
            ServerPlayer owner = server == null ? null : server.getPlayerList().getPlayer(ownerId);
            if (owner == null || owner.hasDisconnected()) {
                return;
            }
            GpPetRegistry.PetDef def = GpOwnership.equippedPetDef(ownerId);
            if (def != null && !ACTIVE.containsKey(ownerId)) {
                spawn(owner, def);
            }
        });
    }

    /** Tick: bay theo chủ + teleport khi quá xa. Chạy mỗi TICK_PERIOD ticks. */
    /** Yêu cầu sinh pet - THỰC HIỆN SAU vòng lặp để không put vào map khi đang iterate
     *  (sửa crash ConcurrentModificationException). */
    private record PendingSpawn(ServerPlayer owner, GpPetRegistry.PetDef def) {
    }

    /**
     * Tick chính: bảo trì nặng (offline/tháo/dimension/buff/sparkle/sweep) mỗi
     * TICK_PERIOD ticks, còn DI CHUYỂN chạy MỖI TICK để mượt (không dứt dứt).
     */
    public static void tick(MinecraftServer server) {
        long tickCount = server.getTickCount();
        if (tickCount % TICK_PERIOD == 0) {
            maintenance(server);
        }
        // Di chuyển tự nhiên mỗi tick - đi bộ (trọng lực + va chạm) hoặc bị cưỡi
        if (!ACTIVE.isEmpty()) {
            for (Map.Entry<UUID, PetRef> entry : ACTIVE.entrySet()) {
                ServerPlayer owner = server.getPlayerList().getPlayer(entry.getKey());
                if (owner == null) {
                    continue; // offline - bảo trì sẽ dọn
                }
                Entity pet = entry.getValue().get();
                if (pet == null || pet.level() != owner.level()) {
                    continue; // mất/đổi dimension - bảo trì sẽ sinh lại
                }
                PetRef ref = entry.getValue();
                if (pet.hasPassenger(owner) || owner.getVehicle() == pet) {
                    // Đang bị cưỡi -> pet di chuyển theo điều khiển của chủ
                    rideControl(owner, pet, ref);
                } else if (owner.isPassenger()) {
                    // Chủ đang cưỡi thứ khác -> pet đứng chờ (không chạy theo trượt phù)
                    moveNaturally(pet, ref, 0, 0, 0, 0);
                } else {
                    walkFollow(owner, pet, ref);
                }
            }
        }
    }

    /**
     * Chuột phải lên pet (chỉ chủ, CHỈ TAY CHÍNH) để CƯỠI.
     * Sửa bug "cưỡi lên rồi bị xường ngay": UseEntityCallback bắn cho CẢ 2 tay - tay 1
     * cưỡi lên, tay 2 thấy hasPassenger -> xường ngay. Giờ: chỉ main hand mount;
     * đang cưỡi thì click KHÔNG làm gì (xường bằng Shift như vanilla).
     *
     * @return true = đã xử lý (consume event)
     */
    public static boolean handleRideClick(ServerPlayer player, Entity entity,
                                          net.minecraft.world.InteractionHand hand) {
        if (hand != net.minecraft.world.InteractionHand.MAIN_HAND) {
            return false; // bỏ qua offhand - nguyên nhân cưỡi rồi xường ngay
        }
        if (player == null || entity == null
                || !GpState.config().petRideEnabled
                || !entity.getTags().contains(TAG_PET_ID)) {
            return false;
        }
        UUID owner = ENTITY_OWNER.get(entity.getUUID());
        if (owner == null || !owner.equals(player.getUUID())) {
            return false; // không phải pet của mình -> không ăn click
        }
        if (entity.hasPassenger(player)) {
            return true; // đang cưỡi: click không làm gì (xường bằng Shift)
        }
        if (player.isPassenger()) {
            return false; // đang cưỡi thứ khác
        }
        boolean ok = player.startRiding(entity, true, false);
        // v3.1 CHẨN ĐOÁN rồng: ghi lại mọi lần cưỡi (thành công/thất bại + loại entity)
        LOGGER.info("[RIDE] {} cưỡi {} ({}): {}",
                player.getName().getString(), entity.getType().toString(),
                entity.getClass().getSimpleName(), ok ? "OK" : "THAT BAI");
        if (ok) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "§a🐾 Đã cưỡi " + entity.getName().getString()
                            + "§a! Di chuyển bằng WASD, §eSpace §ađể nhảy, §eShift §ađể xuống."));
        } else {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "§cKhông cưỡi được ngay lúc này, thử lại nhé."));
        }
        return true;
    }

    /** Bảo trì định kỳ mỗi 10 ticks (mọi việc trừ di chuyển mượt). */
    private static void maintenance(MinecraftServer server) {
        // Dọn pet BỊ KẸT/STRAY (kẹt ở cổng nether, sót sau crash, nhân bản qua cổng)
        // định kỳ 60s - chỉ quét level đang có người chơi (rẻ).
        if (server.getTickCount() % 1200 == 0) {
            sweepStrays(server);
            // v3.1: quét dọn entity ANIMATION sót (rương/hiệu ứng bị gián đoạn) mỗi 60s
            // - trước đây chỉ dọn khi restart nên world tích block_display kẹt
            java.util.List<net.minecraft.server.level.ServerLevel> lvls = new java.util.ArrayList<>();
            server.getAllLevels().forEach(lvls::add);
            int sweptAnim = GpChestAnimation.sweepLeftoversNow(
                    lvls.toArray(new net.minecraft.server.level.ServerLevel[0]));
            if (sweptAnim > 0) {
                LOGGER.info("[GachaPet] don {} entity animation sot trong world.", sweptAnim);
            }
        }
        // Người chơi online có pet trang bị nhưng chưa được theo dõi (relog/join) -> sinh lại
        // (KHÔNG sinh khi chủ đang bật Ẩn Pet - chỉ ẩn hình ảnh)
        respawnMissing(server);
        if (ACTIVE.isEmpty()) {
            return;
        }
        List<PendingSpawn> deferredSpawns = new ArrayList<>();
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
                // Đã tháo pet: gỡ buff do pet cấp (theo dõi nguồn - không xoá effect ngoài)
                GpBuffManager.remove(owner.getUUID());
                discardQuietly(entry.getValue());
                iterator.remove();
                continue;
            }
            if (!GpVisibilitySettings.isVisible(owner.getUUID())) {
                // Đang Ẩn Pet: thu hồi entity (chỉ hình ảnh) nhưng GIỮ buff + dữ liệu;
                // không sinh lại cho tới khi bấm Hiện Pet
                discardQuietly(entry.getValue());
                iterator.remove();
                continue;
            }
            // Cache sở hữu cũ -> làm mới bất đồng bộ (thread DB, không block tick)
            if (GpOwnership.isStale(owner.getUUID())) {
                GpOwnership.refresh(owner.getUUID());
            }
            // Reassert buff theo chu kỳ config (không cộng dồn - amplifier cố định)
            if (server.getTickCount() % Math.max(20, GpState.config().buffReapplyTicks) == 0) {
                GpBuffManager.reassert(owner, def);
            }
            // Lấp lánh theo cấp pet (config bật/tắt + số particle)
            sparkle(owner, def, server.getTickCount());
            Entity entity = entry.getValue().get();
            if (entity == null) {
                // Entity mất (crash/restart/chunk unload) - sinh lại SAU vòng lặp (sửa CME)
                deferredSpawns.add(new PendingSpawn(owner, def));
                continue;
            }
            // Đổi dimension (vd chủ đi qua cổng nether): pet NoAI không tự qua cổng được ->
            // dọn entity cũ + sinh lại ở dimension mới theo chủ.
            if (!(owner.level() instanceof ServerLevel ownerLevel) || entity.level() != ownerLevel) {
                ENTITY_OWNER.remove(entity.getUUID());
                entity.discard();
                deferredSpawns.add(new PendingSpawn(owner, def));
                continue;
            }
            // Cấm pet dùng cổng: cooldown liên tục -> không bao giờ tự teleport/nhân bản
            // qua nether portal. "Đi qua cổng" do logic discard+respawn phía trên lo.
            if (entity instanceof Mob mob) {
                mob.setPortalCooldown(20);
            }
        }
        // Sinh pet SAU khi vòng lặp kết thúc - không còn mutation trong iteration
        for (PendingSpawn pending : deferredSpawns) {
            spawn(pending.owner(), pending.def());
        }
    }

    /**
     * Quét dọn MỌI entity pet (tag rankquest_gachapet) không phải pet hợp lệ đang sống:
     * xử lý tận gốc tình trạng "kẹt vĩnh viễn ở cổng nether rồi sinh ra pet khác" -
     * entity cũ bị bỏ lại ở dimension khác / xa vị trí spawn (chỉ dọn bán kính 64 là
     * không đủ). Chỉ quét level có người chơi để không đốt CPU.
     */
    private static void sweepStrays(MinecraftServer server) {
        java.util.Set<UUID> liveEntities = new java.util.HashSet<>();
        for (PetRef ref : ACTIVE.values()) {
            Entity e = ref.get();
            if (e != null) {
                liveEntities.add(e.getUUID());
            }
        }
        int removed = 0;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) {
                continue;
            }
            List<Entity> doomed = new ArrayList<>();
            level.getAllEntities().forEach(e -> {
                if (!e.isRemoved() && e.getTags().contains(TAG_PET_ID)
                        && !liveEntities.contains(e.getUUID())) {
                    doomed.add(e);
                }
            });
            for (Entity e : doomed) {
                ENTITY_OWNER.remove(e.getUUID());
                e.discard();
                removed++;
            }
        }
        if (removed > 0) {
            LOGGER.info("[GachaPet] da don {} pet roi lac/ket o cong (sweepStrays).", removed);
        }
    }

    /**
     * Đi theo chủ TỰ NHIÊN: đi bộ có trọng lực + va chạm (Entity.move) như mob thường,
     * không "dịch chuyển" theo vị trí. Nếu bị chặn thì tự nhảy qua block 1 cao.
     */
    private static void walkFollow(ServerPlayer owner, Entity pet, PetRef ref) {
        Vec3 ownerPos = owner.position();
        // Chủ có DI CHUYỂN thật không? (xoay camera/đứng yên KHÔNG tính - sửa bug pet
        // chạy vòng lặp mãi không đứng yên để chủ click cưỡi)
        boolean ownerMoved = Double.isNaN(ref.lastOwnerX)
                || (ownerPos.x - ref.lastOwnerX) * (ownerPos.x - ref.lastOwnerX)
                        + (ownerPos.z - ref.lastOwnerZ) * (ownerPos.z - ref.lastOwnerZ) > 0.0025;
        ref.lastOwnerX = ownerPos.x;
        ref.lastOwnerZ = ownerPos.z;

        Vec3 target = behindPoint(owner);
        Vec3 petPos = pet.position();
        double dx = target.x - petPos.x;
        double dz = target.z - petPos.z;
        double distSq = dx * dx + dz * dz;
        if (petPos.distanceTo(ownerPos) > TELEPORT_DISTANCE) {
            // Quá xa: teleport về sau lưng chủ (vẫn giữ hành vi cũ)
            pet.snapTo(target.x, owner.getY() + 0.8, target.z, owner.getYRot(), 0.0f);
            ref.vy = 0;
            if (owner.level() instanceof ServerLevel ownerLevel) {
                ownerLevel.sendParticles(ParticleTypes.PORTAL,
                        petPos.x, petPos.y + 1.0, petPos.z, 12, 0.3, 0.5, 0.3, 0.05);
            }
            return;
        }
        // v3.1 (yêu cầu): pet chỉ DI CHUYỂN khi chủ cách xa >= followDistance (mặc định 2
        // block) - dưới ngưỡng thì ĐỨNG YÊN, hết hiện tượng tự nhích/dịch chuyển qua sau lưng
        // (kể cả khi chủ đang đi; chạm ngưỡng thì mới bám theo)
        double ownerDistSq = petPos.distanceToSqr(ownerPos);
        double followDist = Math.max(0.5, GpState.config().followDistance);
        if (ownerDistSq < followDist * followDist) {
            moveNaturally(pet, ref, 0, 0, 0, 0); // chỉ trọng lực, đứng yên
            pet.setYRot(lerpAngle(pet.getYRot(), owner.getYRot(), 0.25f));
            return;
        }
        double speed = 0.0;
        if (distSq > 0.2 * 0.2) {
            // Tốc độ theo khoảng cách ngang tới điểm sau lưng: 0.1 -> 0.45 block/tick (~9 block/s)
            double dist = Math.sqrt(distSq);
            speed = Math.min(0.45, Math.max(0.1, dist * 0.18));
        }
        if (ref.flying) {
            // PET BIẾT BAY: bay lượn 3D về điểm sau vai chủ (không trọng lực, không sà xuống đất)
            flyToward(pet, ref, hoverTarget(owner), speed);
            pet.setYRot(lerpAngle(pet.getYRot(), owner.getYRot(), 0.25f));
            return;
        }
        moveNaturally(pet, ref, dx, dz, speed, 0.0);
        pet.setYRot(lerpAngle(pet.getYRot(), owner.getYRot(), 0.25f));
    }

    /** Điểm bay: sau vai chủ, cao hơn chân theo config + nhấp nhô sin nhẹ. */
    private static Vec3 hoverTarget(ServerPlayer owner) {
        Vec3 behind = behindPoint(owner);
        double bob = Math.sin(System.currentTimeMillis() / 90L) * 0.12;
        return new Vec3(behind.x, owner.getY() + GpState.config().flyingHeight + bob, behind.z);
    }

    /** Bay 3D không trọng lực: tiến thẳng về target, giữ va chạm (không xuyên tường). */
    private static void flyToward(Entity pet, PetRef ref, Vec3 target, double speed) {
        Vec3 offset = target.subtract(pet.position());
        double dist = offset.length();
        if (dist < 0.08) {
            ref.vy = 0;
            pet.setDeltaMovement(Vec3.ZERO);
            return;
        }
        double step = Math.min(speed > 0 ? speed : 0.12, dist);
        Vec3 motion = offset.scale(step / dist);
        ref.vy = motion.y;
        pet.setDeltaMovement(motion);
        pet.move(net.minecraft.world.entity.MoverType.SELF, motion);
    }

    /** Mob này có biết bay không (theo config flyingMobs)? */
    public static boolean isFlyingMob(String mobEntityType) {
        return mobEntityType != null && GpState.config().flyingMobs.contains(
                mobEntityType.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Di chuyển vật lý tự nhiên: trọng lực + va chạm + tự nhảy khi bị block chặn.
     * Dùng Entity.move (MoverType.SELF) nên pet KHÔNG xuyên tường, rơi đúng vật lý,
     * client tự animate chân theo delta vị trí - nhìn như mob đi bộ bình thường.
     */
    private static void moveNaturally(Entity pet, PetRef ref,
                                      double dx, double dz, double speed, double jumpBoost) {
        double vx = 0;
        double vz = 0;
        if (speed > 0 && (dx != 0 || dz != 0)) {
            double len = Math.sqrt(dx * dx + dz * dz);
            vx = dx / len * speed;
            vz = dz / len * speed;
        }
        boolean onGround = pet.onGround();
        double vy;
        if (jumpBoost > 0 && onGround) {
            // v3 FIX "cưỡi pet không nhảy lên nổi 1 block": động lượng nhảy PHẢI được
            // giữ trong ref.vy để các tick sau tiếp tục bay lên theo trọng lực. Trước đây
            // vy chỉ dùng đúng 1 tick rồi ref.vy lại = 0 -> pet nhấc ~0.5 block rồi tụt.
            vy = jumpBoost;
            ref.vy = jumpBoost;
        } else {
            ref.vy = Math.max(-MAX_FALL, ref.vy - GRAVITY);
            vy = ref.vy;
            if (onGround && vy < 0) {
                vy = 0; // đứng trên đất - không rơi tiếp
                ref.vy = 0;
            }
        }
        pet.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(vx, vy, vz));
        // Tự nhảy qua block 1 cao khi bị chặn ngang (như mob vanilla có pathfinding).
        // v3 FIX: chỉ set động lượng (0.42 = cú nhảy vanilla ≈ 1.25 block) và ĐỂ các
        // tick sau mang theo trọng lực - trước đây gán ref.vy = 0 ngay sau 1 move
        // nên chỉ nhấc 0.42 rồi rơi, không bao giờ lên nổi block đầy.
        if (pet.horizontalCollision && pet.onGround()) {
            ref.vy = Math.max(ref.vy, 0.42);
            pet.setDeltaMovement(pet.getDeltaMovement().x, Math.max(
                    pet.getDeltaMovement().y, 0.42), pet.getDeltaMovement().z);
        }
    }

    /**
     * CƯỠI PET: pet đi theo điều khiển của người cưỡi (chỉ chủ) - tiến/lùi/rẽ theo input,
     * space để nhảy, có trọng lực + va chạm như cưỡi ngựa.
     *
     * <p><b>Đọc input ĐÚNG API 1.21.2+:</b> khi đang ngồi trên vehicle, client gửi
     * {@code ServerboundPlayerInputPacket} và server đọc qua
     * {@link ServerPlayer#getLastClientInput()} (record Input: forward/backward/left/
     * right/jump/shift/sprint). Các field cũ {@code xxa/zza} KHÔNG được cập nhật khi
     * passenger — đây là nguyên nhân pet không nghe điều khiển.</p>
     */
    private static void rideControl(ServerPlayer rider, Entity pet, PetRef ref) {
        GpConfig cfg = GpState.config();
        double speed = Math.max(0.1, cfg.petRideSpeed);
        var input = rider.getLastClientInput();
        float forward = (input.forward() ? 1f : 0f) - (input.backward() ? 1f : 0f);
        float strafe = (input.left() ? 1f : 0f) - (input.right() ? 1f : 0f);
        if (input.sprint()) {
            speed = Math.min(2.5, speed * 1.6); // sprint cưỡi nhanh hơn
        }
        double yawRad = Math.toRadians(rider.getYRot());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        // left = quay forward 90°: (fz, -fx)
        double dx = fx * forward + fz * strafe;
        double dz = fz * forward - fx * strafe;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > 1.0) {
            dx /= len;
            dz /= len;
        }
        double jumpBoost = 0;
        if (ref.flying) {
            // PET BIẾT BAY khi cưỡi: Space = bay LÊN liên tục; thả ra lơ lửng êm;
            // v3 MỚI - BAY THEO TẦM NHÌN: ngước lên = bò lên từ từ, cúi đầu xuống =
            // HẠ TỪ TỪ theo độ cúi (như bay elytra/creative), không cần bấm phím nào.
            if (input.jump()) {
                ref.vy = Math.min(0.6, ref.vy + 0.12);
            } else {
                // v3.1 FIX "vẫn không bay xuống được": bám sát tầm nhìn TRỰC TIẾP
                // (không còn quán tính ref.vy*0.6 làm chậm/kẹt). Cúi đầu = HẠ NGAY,
                // ngước lên = BAY LÊN NGAY, nhìn ngang (±8°) = lơ lửng êm.
                float pitch = rider.getXRot(); // -90 = nhìn thẳng lên, +90 = nhìn thẳng xuống
                if (Math.abs(pitch) > 8) {
                    double target = -Math.sin(Math.toRadians(pitch)) * 0.14;
                    target = Math.max(-0.45, Math.min(0.4, target));
                    ref.vy = target; // đặt thẳng - không tích lũy, không kẹt
                } else {
                    ref.vy = ref.vy * 0.5; // giảm dần - lơ lửng êm
                    if (Math.abs(ref.vy) < 0.01) {
                        ref.vy = 0;
                    }
                }
            }
            Vec3 motion = new Vec3(dx / Math.max(1.0, len) * speed * Math.min(1.0, len),
                    ref.vy, dz / Math.max(1.0, len) * speed * Math.min(1.0, len));
            if (len > 0.01) {
                pet.move(net.minecraft.world.entity.MoverType.SELF, motion);
                pet.setDeltaMovement(motion);
            } else if (Math.abs(ref.vy) > 0.001) {
                pet.move(net.minecraft.world.entity.MoverType.SELF, new Vec3(0, ref.vy, 0));
                pet.setDeltaMovement(new Vec3(0, ref.vy, 0));
            }
            pet.setYRot(rider.getYRot());
            return;
        }
        if (input.jump() && pet.onGround()) {
            jumpBoost = Math.max(0.3, cfg.petRideJumpPower);
        }
        if (len > 0.01 || jumpBoost > 0 || !pet.onGround()) {
            moveNaturally(pet, ref, dx, dz, speed * Math.max(0.0, Math.min(1.0, len)), jumpBoost);
        } else {
            moveNaturally(pet, ref, 0, 0, 0, 0);
        }
        pet.setYRot(rider.getYRot());
    }

    /** Điểm sau lưng chủ (tính đúng theo yaw: yaw 0 = hướng +Z). */
    private static Vec3 behindPoint(ServerPlayer owner) {
        double yawRad = Math.toRadians(owner.getYRot());
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        return owner.position().subtract(fx * FOLLOW_DISTANCE, 0, fz * FOLLOW_DISTANCE);
    }

    /** Nội suy góc an toàn (không nhảy qua biên 360°). */
    private static float lerpAngle(float current, float target, float factor) {
        float delta = target - current;
        while (delta > 180.0f) {
            delta -= 360.0f;
        }
        while (delta < -180.0f) {
            delta += 360.0f;
        }
        return current + delta * factor;
    }

    /**
     * Người chơi online có pet trang bị nhưng KHÔNG có entry theo dõi (vừa relog, vừa join,
     * hoặc entity mất sau restart) -> sinh lại pet. Sửa bug "buff còn nhưng không thấy pet":
     * sau disconnect map bị xoá nên vòng tick cũ không bao giờ duyệt lại player này.
     */
    private static void respawnMissing(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (ACTIVE.containsKey(player.getUUID())) {
                continue;
            }
            if (!GpVisibilitySettings.isVisible(player.getUUID())) {
                continue; // đang Ẩn Pet - không sinh (chỉ ẩn hình ảnh, buff vẫn chạy)
            }
            GpPetRegistry.PetDef def = GpOwnership.equippedPetDef(player.getUUID());
            if (def == null) {
                continue;
            }
            // Cache cũ -> làm mới bất đồng bộ; pet sẽ sinh ở chu kỳ tick kế tiếp
            if (GpOwnership.isStale(player.getUUID())) {
                GpOwnership.refresh(player.getUUID());
                continue;
            }
            spawn(player, def);
        }
    }

    /** Hiệu ứng lấp lánh liên tục khi pet đang trang bị - theo cấp, có giới hạn tài nguyên. */
    private static void sparkle(ServerPlayer owner, GpPetRegistry.PetDef def, long tickCount) {
        GpConfig cfg = GpState.config();
        if (!cfg.petSparkleEnabled || !cfg.animationParticlesEnabled) {
            return;
        }
        if (tickCount % Math.max(10, cfg.sparklePeriodTicks) != 0) {
            return;
        }
        int count = switch (def.rarity()) {
            case RARE -> cfg.sparkleRareCount;
            case UNCOMMON -> cfg.sparkleUncommonCount;
            default -> cfg.sparkleCommonCount;
        };
        if (count <= 0 || !(owner.level() instanceof ServerLevel level)) {
            return;
        }
        Entity pet = ACTIVE.get(owner.getUUID()) == null ? null : ACTIVE.get(owner.getUUID()).get();
        if (pet == null) {
            return;
        }
        Vec3 pos = pet.position().add(0, 0.8, 0);
        var particle = switch (def.rarity()) {
            case RARE -> ParticleTypes.END_ROD;       // nổi bật nhất
            case UNCOMMON -> ParticleTypes.HAPPY_VILLAGER;
            default -> ParticleTypes.CLOUD;           // Thường: khiêm tốn
        };
        // Per-viewer: chủ ẩn pet -> KHÔNG gửi particle cho chủ, người khác vẫn thấy
        boolean ownerHidden = !GpVisibilitySettings.isVisible(owner.getUUID());
        for (ServerPlayer viewer : net.fabricmc.fabric.api.networking.v1.PlayerLookup.tracking(pet)) {
            if (ownerHidden && viewer.getUUID().equals(owner.getUUID())) {
                continue;
            }
            level.sendParticles(viewer, particle, false, false,
                    pos.x, pos.y, pos.z, count, 0.3, 0.3, 0.3, 0.01);
        }
    }

    private static void discardQuietly(PetRef ref) {
        Entity entity = ref.get();
        if (entity != null) {
            entity.discard();
        }
    }

    /**
     * Thu nhỏ pet qua attribute SCALE của vanilla (1.20.5+): tính scale theo chiều cao
     * cơ bản của mob để đạt đúng chiều cao config (vd 0.9 = nửa player). Hitbox thay
     * đổi theo scale một cách chuẩn của vanilla (refreshDimensions) - không lọt tường.
     */
    private static void applyScale(Mob mob) {
        double targetHeight = GpState.config().petScaleHeight;
        if (targetHeight <= 0) {
            return; // tắt thu nhỏ
        }
        try {
            var scaleAttr = mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
            if (scaleAttr == null) {
                return; // mob không hỗ trợ attribute scale -> bỏ qua an toàn
            }
            float baseHeight = Math.max(0.1f, mob.getType().getHeight());
            float scale = (float) Math.max(0.05, Math.min(2.0, targetHeight / baseHeight));
            scaleAttr.setBaseValue(scale);
            mob.refreshDimensions();
        } catch (Exception e) {
            LOGGER.debug("[GachaPet] khong thu nho duoc pet {}: {}", mob.getType(), e.toString());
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
        for (PetRef ref : ACTIVE.values()) {
            discardQuietly(ref);
        }
        ACTIVE.clear();
        ENTITY_OWNER.clear();
    }
}
