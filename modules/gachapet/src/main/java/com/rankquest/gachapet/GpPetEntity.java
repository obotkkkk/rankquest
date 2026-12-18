package com.rankquest.gachapet;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Entity pet đi theo chủ – bất tử, không va chạm, teleport khi chủ đi quá xa.
 *
 * <p>Là subclass của AgeableMob để có thể render dưới dạng mob vanilla (chicken, wolf, fox...).
 * Chỉ spawn trên server khi player equip pet.</p>
 */
public class GpPetEntity extends AgeableMob {

    /** UUID chủ sở hữu (player đang equipped con pet này). */
    private final UUID ownerUuid;

    /** Tên hiển thị trong GUI / tag name. */
    private String ownerName = "Unknown";

    /** Khoảng cách tối đa trước khi teleport về chủ (gần hơn range teleport để tránh lag). */
    private static final int SAFE_TELEPORT_RANGE = 48; // blocks
    private static final int TELEPORT_COOLDOWN = 60; // ticks (~3s)

    private int teleportCooldown = 0;
    private boolean invulnerable = true;

    public GpPetEntity(EntityType<? extends AgeableMob> type, Level level, UUID ownerUuid) {
        super(type, level);
        this.ownerUuid = ownerUuid;
        this.noPhysics = true;          // không va chạm với block
        this.invulnerable = true;       // bất tử mặc định
        this.yBodyRot = this.getYRot(); // giữ hướng quay
    }

    /** Owner UUID của pet. */
    public UUID getOwnerUuid() { return ownerUuid; }

    /** Owner name (từ NBT hoặc lúc spawn). */
    @Override
    public String getName() {
        var customName = this.getCustomName();
        if (customName != null && !customName.getString().isEmpty()) {
            return customName.getString();
        }
        return ownerName + "'s pet";
    }

    public void setOwnerName(String name) {
        this.ownerName = name;
    }

    public boolean isInvulnerable() { return invulnerable; }
    public void setInvulnerable(boolean val) { this.invulnerable = val; }

    // ===== Không nhận sát thương =====

    @Override
    public boolean isNoGravity() { return false; }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new PetNavigation(this, level);
    }

    @Override
    public void baseTick() {
        if (this.level().isClientSide) {
            super.baseTick();
            return;
        }
        // Giữ health đầy (bất tử)
        if (this.getHealth() < this.getMaxHealth()) {
            this.setHealth(this.getMaxHealth());
        }
        // Teleport nếu chủ đi quá xa
        if (teleportCooldown > 0) {
            teleportCooldown--;
        } else if (shouldTeleport()) {
            teleportToOwner();
            teleportCooldown = TELEPORT_COOLDOWN;
        }
        super.baseTick();
    }

    /** Kiểm tra xem pet có cần teleport về chủ không. */
    private boolean shouldTeleport() {
        if (!(this.level() instanceof ServerLevel serverLevel)) return false;
        var playerOpt = getOwnerPlayer(serverLevel);
        return playerOpt.isPresent() && this.distanceToSqr(playerOpt.get()) > SAFE_TELEPORT_RANGE * SAFE_TELEPORT_RANGE;
    }

    /** Teleport đến vị trí hiện tại của chủ. */
    private void teleportToOwner() {
        if (!(this.level() instanceof ServerLevel serverLevel)) return;
        var playerOpt = getOwnerPlayer(serverLevel);
        if (playerOpt.isEmpty()) return;
        var player = playerOpt.get();
        Vec3 pos = player.position();
        this.teleportTo(pos.x, pos.y + 1.5, pos.z);
    }

    /** Lấy player sở hữu từ UUID. */
    private java.util.Optional<Player> getOwnerPlayer(ServerLevel level) {
        var server = level.getServer();
        if (server == null) return java.util.Optional.empty();
        var player = server.getPlayerList().getPlayerByUUID(ownerUuid);
        return java.util.Optional.ofNullable(player);
    }

    // ===== Follow owner (đi theo chủ) =====

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FollowOwnerGoal(this, 1.0D, 10.0F, 4.0F, false));
    }

    // ===== Sinh vật không bị sinh ra tự nhiên =====

    @Override
    public boolean canSpawn(net.minecraft.world.entity.SpawnPlacements placement, net.minecraft.world.entity.SpawnReason reason) {
        return false;
    }

    // ===== Không chết =====

    @Override
    public void die(DamageSource source) {
        // Pet không bao giờ chết – chỉ reset health
        this.setHealth(this.getMaxHealth());
        this.remove(net.minecraft.world.entity.Entity.RemovalReason.KILLED);
    }

    // ===== Đánh dấu là entity tùy chỉnh =====

    @Override
    public boolean ignoreExplosion() { return true; }

    @Override
    protected void dropEquipment() { /* pet không drop đồ */ }

    // ===== Không spawn trứng được =====

    @Override
    public boolean canBeCollidedWith() { return false; } // Không va chạm!

    @Override
    public float getWalkTargetValue(Vec3 pos, net.minecraft.world.level.BlockGetter reader) {
        return 0.0f;
    }

    /** Tạo AttributeSupplier mặc định cho pet. */
    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 100.0)  // HP cao giả nhưng thực tế không nhận DMG
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ARMOR, 0);
    }

    /** Factory method để spawn pet entity. */
    public static GpPetEntity create(Level level, UUID ownerUuid, EntityType<?> type) {
        return new GpPetEntity((EntityType<? extends AgeableMob>) type, level, ownerUuid);
    }
}
