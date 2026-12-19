package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Animation rương 3D "vip" (phương án A): rương chest bay + xoay trước mặt người chơi,
 * hiệu ứng particle + sound, rương "mở" (sound nắp + nổ particle), item thưởng hiện ra
 * lơ lửng phát sáng, rồi trao thưởng.
 *
 * <p>Kỹ thuật: Display entity spawn bằng NBT qua {@link EntityType#loadEntityRecursive}
 * (1.21.11 không còn setter công khai cho block_state/item/transformation).
 * Chuyển động mượt qua {@code InterpolationHandler.interpolateTo}.</p>
 */
public final class GpChestAnimation {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Player đang xem animation (chặn quay tiếp trong lúc animation chạy). */
    private static final Map<UUID, Boolean> PLAYING = new HashMap<>();

    private GpChestAnimation() {
    }

    public static void clearPlaying(UUID playerId) {
        PLAYING.remove(playerId);
    }

    public static boolean isPlaying(UUID playerId) {
        return PLAYING.containsKey(playerId);
    }

    /**
     * Chạy animation rương mở thưởng.
     *
     * @param rewardIcon  item hiển thị trong ItemDisplay (bản sao, không phải item thật)
     * @param onDone      gọi trên server thread sau khi animation kết thúc (trao thưởng ở đây)
     */
    public static void play(ServerPlayer player, ItemStack rewardIcon, Runnable onDone) {
        if (player == null || rewardIcon == null || rewardIcon.isEmpty()) {
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        if (PLAYING.containsKey(player.getUUID())) {
            // Đang xem animation khác -> trao thưởng luôn, không delay
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        PLAYING.put(player.getUUID(), true);

        ServerLevel level = player.level() instanceof ServerLevel sl ? sl : null;
        if (level == null) {
            PLAYING.remove(player.getUUID());
            if (onDone != null) {
                onDone.run();
            }
            return;
        }

        Vec3 eye = player.getEyePosition();
        Vec3 forward = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        Vec3 base = eye.add(forward.scale(2.2)).subtract(0, 0.6, 0);

        Entity chest = spawnChest(level, base);
        if (chest == null) {
            PLAYING.remove(player.getUUID());
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        sound(level, base, SoundEvents.ENDER_EYE_LAUNCH, 1.0f, 1.2f);

        var sched = RankQuestAPI.scheduler();
        if (sched == null) {
            cleanup(level, chest, null);
            PLAYING.remove(player.getUUID());
            if (onDone != null) {
                onDone.run();
            }
            return;
        }

        // ===== Pha 1: rương bay lên + xoay (0 -> 18 ticks) =====
        for (int step = 1; step <= 6; step++) {
            final int s = step;
            sched.laterTicks(step * 3, () -> {
                if (guard(player, level, chest)) {
                    return;
                }
                Vec3 target = base.add(0, 0.06 * s, 0);
                chest.getInterpolation().interpolateTo(
                        target,
                        player.getYRot() + s * 60.0f, // xoay 60°/bước
                        0.0f);
            });
        }

        // ===== Pha 2: "mở rương" - sound nắp + particle xoáy (20 ticks) =====
        sched.laterTicks(20, () -> {
            if (guard(player, level, chest)) {
                return;
            }
            sound(level, base, SoundEvents.CHEST_OPEN, 1.0f, 0.8f);
            level.sendParticles(ParticleTypes.END_ROD,
                    base.x, base.y + 0.8, base.z, 24, 0.45, 0.45, 0.45, 0.08);
            level.sendParticles(ParticleTypes.PORTAL,
                    base.x, base.y + 0.5, base.z, 30, 0.6, 0.4, 0.6, 0.6);
        });

        // ===== Pha 3: item thưởng hiện ra lơ lửng phát sáng (24 ticks) =====
        final Entity[] itemHolder = new Entity[1];
        sched.laterTicks(24, () -> {
            if (guard(player, level, chest)) {
                return;
            }
            Vec3 itemPos = base.add(0, 1.15, 0);
            itemHolder[0] = spawnItem(level, itemPos, rewardIcon);
            if (itemHolder[0] != null) {
                itemHolder[0].getInterpolation().interpolateTo(
                        itemPos.add(0, 0.25, 0), 0.0f, 0.0f);
            }
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                    itemPos.x, itemPos.y, itemPos.z, 20, 0.4, 0.4, 0.4, 0.35);
            sound(level, itemPos, SoundEvents.PLAYER_LEVELUP, 1.0f, 1.0f);
        });

        // ===== Pha 4: item nhấp nhô + sparkle =====
        for (int step = 1; step <= 4; step++) {
            final int s = step;
            sched.laterTicks(30 + step * 6, () -> {
                if (guard(player, level, chest)) {
                    return;
                }
                Entity item = itemHolder[0];
                if (item != null) {
                    double dy = (s % 2 == 0) ? 0.08 : -0.04;
                    item.getInterpolation().interpolateTo(
                            base.add(0, 1.15 + 0.25 + dy, 0), 0.0f, 0.0f);
                }
                Vec3 ip = base.add(0, 1.4, 0);
                level.sendParticles(ParticleTypes.ENCHANT,
                        ip.x, ip.y, ip.z, 10, 0.35, 0.35, 0.35, 0.6);
            });
        }

        // ===== Pha 5: kết thúc - dọn dẹp + trao thưởng (60 ticks) =====
        sched.laterTicks(60, () -> {
            PLAYING.remove(player.getUUID());
            cleanup(level, chest, itemHolder[0]);
            sound(level, base, SoundEvents.ALLAY_ITEM_GIVEN, 1.0f, 1.0f);
            if (onDone != null && !player.hasDisconnected()) {
                onDone.run();
            }
        });
    }

    /** true = nên bỏ qua frame (player out / level khác / entity mất). */
    private static boolean guard(ServerPlayer player, ServerLevel level, Entity chest) {
        if (player.hasDisconnected() || !PLAYING.containsKey(player.getUUID())) {
            cleanup(level, chest, null);
            PLAYING.remove(player.getUUID());
            return true;
        }
        return chest.isRemoved();
    }

    private static void cleanup(ServerLevel level, Entity chest, Entity item) {
        if (chest != null && !chest.isRemoved()) {
            chest.discard();
        }
        if (item != null && !item.isRemoved()) {
            item.discard();
        }
    }

    private static void sound(ServerLevel level, Vec3 pos, net.minecraft.sounds.SoundEvent sound,
                              float volume, float pitch) {
        level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, volume, pitch);
    }

    // ================= NBT spawn =================

    /** BlockDisplay: rương chest xoay được (billboard FIXED + xoay qua interpolation yRot). */
    private static Entity spawnChest(ServerLevel level, Vec3 pos) {
        try {
            CompoundTag nbt = new CompoundTag();
            nbt.putString("id", "minecraft:block_display");
            CompoundTag state = new CompoundTag();
            state.putString("Name", "minecraft:chest");
            nbt.put("block_state", state);
            nbt.putString("billboard", "fixed");
            nbt.putBoolean("glowing", false);
            nbt.putBoolean("invulnerable", true);
            nbt.putBoolean("NoGravity", true);
            nbt.put("brightness", brightness());
            nbt.put("transformation", transform(1.0f));
            Entity entity = EntityType.loadEntityRecursive(nbt, level,
                    EntitySpawnReason.COMMAND, EntityProcessorKeep.instance());
            if (entity == null) {
                return null;
            }
            entity.setPos(pos.x, pos.y, pos.z);
            return level.addFreshEntity(entity) ? entity : null;
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] spawn rương animation lỗi: {}", e.toString());
            return null;
        }
    }

    /** ItemDisplay: item thưởng lơ lửng, phát sáng, billboard vertical (quay theo người xem). */
    private static Entity spawnItem(ServerLevel level, Vec3 pos, ItemStack stack) {
        try {
            CompoundTag nbt = new CompoundTag();
            nbt.putString("id", "minecraft:item_display");
            CompoundTag itemTag = new CompoundTag();
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(stack.getItem());
            itemTag.putString("id", id == null ? "minecraft:stone" : id.toString());
            itemTag.putInt("count", 1);
            nbt.put("item", itemTag);
            nbt.putInt("item_display", 8); // FIXED
            nbt.putString("billboard", "vertical");
            nbt.putBoolean("glowing", true);
            nbt.putBoolean("invulnerable", true);
            nbt.putBoolean("NoGravity", true);
            nbt.put("brightness", brightness());
            nbt.put("transformation", transform(0.9f));
            Entity entity = EntityType.loadEntityRecursive(nbt, level,
                    EntitySpawnReason.COMMAND, EntityProcessorKeep.instance());
            if (entity == null) {
                return null;
            }
            entity.setPos(pos.x, pos.y, pos.z);
            return level.addFreshEntity(entity) ? entity : null;
        } catch (Exception e) {
            LOGGER.warn("[GachaPet] spawn item animation lỗi: {}", e.toString());
            return null;
        }
    }

    private static CompoundTag brightness() {
        CompoundTag b = new CompoundTag();
        b.putInt("sky", 15);
        b.putInt("block", 15);
        return b;
    }

    /** Transformation NBT dạng đầy đủ: 2 quaternion identity + scale đều + translation 0. */
    private static CompoundTag transform(float scale) {
        CompoundTag t = new CompoundTag();
        t.put("left_rotation", quatIdentity());
        t.put("right_rotation", quatIdentity());
        t.put("scale", floats(scale, scale, scale));
        t.put("translation", floats(0, 0, 0));
        return t;
    }

    private static CompoundTag quatIdentity() {
        ListTag q = new ListTag();
        q.add(net.minecraft.nbt.FloatTag.valueOf(0.0f));
        q.add(net.minecraft.nbt.FloatTag.valueOf(0.0f));
        q.add(net.minecraft.nbt.FloatTag.valueOf(0.0f));
        q.add(net.minecraft.nbt.FloatTag.valueOf(1.0f));
        CompoundTag c = new CompoundTag();
        c.put("quat", q);
        return c;
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float v : values) {
            list.add(net.minecraft.nbt.FloatTag.valueOf(v));
        }
        return list;
    }

    /** EntityProcessor giữ nguyên entity (NOP của vanilla). */
    private static final class EntityProcessorKeep {
        private static net.minecraft.world.entity.EntityProcessor INSTANCE;

        static net.minecraft.world.entity.EntityProcessor instance() {
            if (INSTANCE == null) {
                INSTANCE = net.minecraft.world.entity.EntityProcessor.NOP;
            }
            return INSTANCE;
        }

        private EntityProcessorKeep() {
        }
    }
}
