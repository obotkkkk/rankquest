package com.rankquest.gachapet;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Animation rương gacha "8 rương bay" (v2):
 *
 * <ol>
 *   <li><b>Xuất hiện:</b> 8 rương ảo lần lượt hiện quanh người chơi (phân bố đều trên
 *       vòng tròn) kèm particle + sound.</li>
 *   <li><b>Bay vòng:</b> bay quanh người chơi, xoay + ánh sáng, tốc độ tăng dần.</li>
 *   <li><b>Hội tụ:</b> lần lượt bay về phía trước người chơi, 7 rương phụ biến mất,
 *       rương chính giữ lại.</li>
 *   <li><b>Mở rương:</b> rương chính phát sáng + rung nhẹ, mở kèm sound + particle
 *       theo độ hiếm.</li>
 *   <li><b>Kết quả:</b> item thưởng lơ lửng phát sáng; nếu trúng Pet mới có animation
 *       trứng nứt → pet xuất hiện + lấp lánh chúc mừng.</li>
 * </ol>
 *
 * <p><b>Kỹ thuật & an toàn:</b> Display entity spawn bằng NBT (không tạo block thật,
 * không phá world). Loại rương theo cấp Key: Thường=Chest, Trung Bình=Shulker,
 * Thượng Cổ=Ender Chest. Mọi entity đều gắn tag để quét dọn khi restart giữa chừng.
 * Phần thưởng đã được lưu DB TRƯỚC khi animation chạy → animation bị huỷ (disconnect,
 * chết, đi xa, server restart) không mất phần thưởng, không nhân đôi; {@code onDone}
 * bảo đảm chạy đúng một lần. Guard bỏ frame khi player offline/đổi world/đi quá xa.</p>
 */
public final class GpChestAnimation {

    private static final Logger LOGGER = LoggerFactory.getLogger("RankQuest");

    /** Tag đánh dấu entity animation để dọn dẹp khi restart giữa chừng. */
    public static final String ANIM_TAG = "rankquest_gacha_anim";

    /** Loại rương hiển thị theo cấp Key. */
    public enum ChestKind { CHEST, SHULKER, ENDER }

    /** Player đang xem animation (chặn quay tiếp trong lúc animation chạy).
     *  <p>v3 FIX bug "kẹt Đang quay": giá trị = thời điểm HẾT HẠN (ms). Cờ luôn tự
     *  mở khoá sau animationMaxTicks + 10s dù mọi đường thông thường bị lỡ (exception
     *  giữa chừng, server lag, lỗi NBT...) - không bao giờ kẹt vĩnh viễn nữa.</p> */
    private static final Map<UUID, Long> PLAYING = new ConcurrentHashMap<>();
    /**
     * Thưởng CHỜ TRAO: chỉ trao SAU khi animation kết thúc (đúng yêu cầu "chưa quay xong
     * không phát quà"). Kết quả đã chốt + lưu DB TRƯỚC đó nên an toàn; nếu người chơi
     * disconnect/restart GIỮA animation thì trao NGAY tại sự kiện disconnect (player
     * entity còn tồn tại, inventory vẫn được lưu sau đó) - không mất thưởng.
     */
    /**
     * Thưởng CHỜ TRAO: chỉ trao SAU khi animation kết thúc. v3 FIX "chết cùng lúc nhận
     * quà => mất item": giá trị là {@link BooleanSupplier} - trả về TRUE chỉ khi trao
     * THÀNH CÔNG cho player CÒN SỐNG (resolve FRESH theo UUID, không dùng entity cũ đã
     * chết/respawn). Trả về false -> GIỮ LẠI và tự thử lại khi respawn/join/disconnect.
     * Không mất thưởng, không nhân đôi (bỏ khỏi sổ chỉ khi đã trao xong).
     */
    private static final Map<UUID, java.util.function.BooleanSupplier> PENDING_DELIVERY = new ConcurrentHashMap<>();

    /** Đăng ký phần thưởng chờ trao sau animation (thử lại tới khi trao được). */
    public static void registerPendingDelivery(UUID playerId, java.util.function.BooleanSupplier delivery) {
        if (playerId != null && delivery != null) {
            PENDING_DELIVERY.put(playerId, delivery);
        }
    }

    /**
     * Thử trao phần thưởng đang chờ (animation xong / disconnect / respawn / join).
     *
     * @return true nếu đã trao xong (hoặc không còn gì để trao); false nếu chưa trao được
     *         (player chết/đang respawn) - phần thưởng vẫn giữ lại để thử lần sau.
     */
    public static boolean firePendingDelivery(UUID playerId) {
        if (playerId == null) {
            return true;
        }
        java.util.function.BooleanSupplier delivery = PENDING_DELIVERY.get(playerId);
        if (delivery == null) {
            return true;
        }
        boolean done;
        try {
            done = delivery.getAsBoolean();
        } catch (Throwable t) {
            LOGGER.error("[GachaPet] loi trao thuong cho {}: {}", playerId, t.toString());
            done = false; // giữ lại, thử lần sau (không mất)
        }
        if (done) {
            PENDING_DELIVERY.remove(playerId, delivery);
        }
        return done;
    }

    /** Player online VÀ còn sống (không đang chết/respawn) theo UUID - null nếu không. */
    public static ServerPlayer onlineAlive(UUID playerId) {
        var server = RankQuestAPI.server();
        if (server == null || playerId == null) {
            return null;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null || player.isRemoved() || !player.isAlive()) {
            return null;
        }
        return player;
    }

    private GpChestAnimation() {
    }

    /** Đánh dấu đang quay - kèm hạn tự mở khoá (animation trần tối đa + 10s dự phòng). */
    public static void markPlaying(UUID playerId) {
        if (playerId != null) {
            PLAYING.put(playerId, playingDeadlineMs());
        }
    }

    /** Hạn tự mở khoá: trần animation (ticks) đổi ra ms + 10 giây dự phòng. */
    private static long playingDeadlineMs() {
        int maxTicks = Math.max(40, GpState.config().animationMaxTicks);
        return System.currentTimeMillis() + maxTicks * 50L + 10_000L;
    }

    public static void clearPlaying(UUID playerId) {
        if (playerId != null) {
            PLAYING.remove(playerId);
        }
    }

    public static boolean isPlaying(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        Long deadline = PLAYING.get(playerId);
        if (deadline == null) {
            return false;
        }
        if (System.currentTimeMillis() > deadline) {
            // Hết hạn: tự mở khoá (đường clear thông thường đã lỡ - exception/lag)
            PLAYING.remove(playerId, deadline);
            LOGGER.warn("[GachaPet] animation lock cua {} het han tu dong (bug guard).", playerId);
            return false;
        }
        return true;
    }

    /** v3: số ms còn lại của khoá (0 = không kẹt) - hiển thị trong thông báo để debug server thật. */
    public static long lockRemainingMs(UUID playerId) {
        if (!isPlaying(playerId)) {
            return 0;
        }
        Long deadline = PLAYING.get(playerId);
        return deadline == null ? 0 : Math.max(1, deadline - System.currentTimeMillis());
    }

    /** v3: admin buộc mở khoá TẤT CẢ (lệnh /rq gachapet clearchests). Phần thưởng đang chờ
     *  KHÔNG bị xoá - vẫn được trao khi respawn/join/animation kết thúc. */
    public static int clearAllLocks() {
        int n = PLAYING.size();
        PLAYING.clear();
        return n;
    }

    /** Dọn trạng thái toàn bộ (server stopping) - VẪN trao các thưởng đang chờ (không mất). */
    public static void clearAll() {
        PLAYING.clear();
        for (UUID playerId : List.copyOf(PENDING_DELIVERY.keySet())) {
            firePendingDelivery(playerId);
        }
    }

    /** Quét dọn entity animation sót lại sau restart/crash. */
    public static void sweepLeftovers(ServerLevel... levels) {
        int removed = sweepLeftoversNow(levels);
        if (removed > 0) {
            LOGGER.info("[GachaPet] da don {} entity animation sot lai sau restart.", removed);
        }
    }

    /**
     * v3: Quét dọn TRỰC TIẾP entity animation bị kẹt (rương/hiệu ứng hiển thị vĩnh viễn
     * sau khi animation bị gián đoạn bởi exception/crash) - chạy được BẤT KỲ lúc nào
     * qua lệnh admin {@code /rq gachapet clearchests}. Chỉ discard entity có tag
     * {@link #ANIM_TAG} (do mod sinh ra) - không đụng block/entity thật của người chơi.
     *
     * @return số entity đã xoá
     */
    public static int sweepLeftoversNow(ServerLevel... levels) {
        int removed = 0;
        for (ServerLevel level : levels) {
            if (level == null) {
                continue;
            }
            List<Entity> doomed = new ArrayList<>();
            level.getAllEntities().forEach(e -> {
                if (!e.isRemoved() && e.getTags().contains(ANIM_TAG)) {
                    doomed.add(e);
                }
            });
            for (Entity e : doomed) {
                e.discard();
                removed++;
            }
        }
        return removed;
    }

    /** Chạy animation mở rương (không reveal pet). */
    public static void play(ServerPlayer player, ChestKind kind, ItemStack rewardIcon, Runnable onDone) {
        playReveal(player, kind, rewardIcon, null, false, onDone);
    }

    /**
     * Chạy animation đầy đủ.
     *
     * @param revealDef  pet sẽ "nở ra" sau khi mở rương (null = không reveal pet)
     * @param isNewPet   true = trúng pet mới (hiệu ứng chúc mừng + reveal trứng)
     * @param onDone     gọi đúng một lần trên server thread khi kết thúc
     */
    public static void playReveal(ServerPlayer player, ChestKind kind, ItemStack rewardIcon,
                                  GpPetRegistry.PetDef revealDef, boolean isNewPet, Runnable onDone) {
        GpConfig cfg = GpState.config();
        Runnable finish = once(onDone);
        // v3 FIX bug "kẹt đang quay": mọi đường thoát sớm đều phải mở khoá + trao thưởng
        // (onDone của caller đã clearPlaying; try/catch dưới bảo vệ thêm nếu task throw).
        if (player == null || rewardIcon == null || rewardIcon.isEmpty()) {
            clearPlaying(player == null ? null : player.getUUID());
            firePendingDelivery(player == null ? null : player.getUUID());
            finish.run();
            return;
        }
        if (!cfg.chestAnimationEnabled) {
            clearPlaying(player.getUUID());
            firePendingDelivery(player.getUUID());
            finish.run();
            return;
        }
        Vec3 anchor0 = player.position();
        ServerLevel level = player.level() instanceof ServerLevel sl ? sl : null;
        if (level == null) {
            clearPlaying(player.getUUID());
            firePendingDelivery(player.getUUID());
            finish.run();
            return;
        }
        var sched = RankQuestAPI.scheduler();
        if (sched == null) {
            clearPlaying(player.getUUID());
            firePendingDelivery(player.getUUID());
            finish.run();
            return;
        }
        // Làm mới hạn tự mở khoá từ lúc animation THỰC SỰ bắt đầu (DB latency không ăn vào hạn)
        markPlaying(player.getUUID());
        try {
            scheduleAnimation(player, level, cfg, kind, rewardIcon, revealDef, isNewPet, finish);
        } catch (Throwable t) {
            // BUG GUARD: lỗi khi xếp lịch (vd NBT/registry) -> KHÔNG kẹt cờ, KHÔNG mất thưởng:
            // dọn entity đã sinh, mở khoá, trao thưởng đang chờ và gọi callback đúng 1 lần.
            LOGGER.error("[GachaPet] loi xếp lịch animation - kết thúc an toàn: {}", t.toString(), t);
            try {
                cleanupAll(level, List.of(), null);
            } catch (RuntimeException ignored) {
                // dọn hết mức có thể, không ném thêm lỗi
            }
            clearPlaying(player.getUUID());
            firePendingDelivery(player.getUUID());
            finish.run();
        }
    }

    /** Toàn bộ lịch animation (tách khỏi playReveal để bọc try/catch trọn vẹn). */
    private static void scheduleAnimation(ServerPlayer player, ServerLevel level, GpConfig cfg,
                                          ChestKind kind, ItemStack rewardIcon,
                                          GpPetRegistry.PetDef revealDef,
                                          boolean isNewPet, Runnable finish) {
        var sched = RankQuestAPI.scheduler();
        Vec3 anchor0 = player.position();
        Vec3 anchor = anchor0;
        Vec3 center = anchor.add(0, 1.1, 0);
        int n = Math.max(4, cfg.animationChestCount);
        double radius = 2.4;
        // Rương chính = rương đầu tiên; tổng ticks chia theo trần config
        int appearTicks = 14;
        int orbitTicks = 40;
        int convergeTicks = 26;
        int openTicks = 22;
        int resultTicks = 26;
        int total = Math.min(cfg.animationMaxTicks, appearTicks + orbitTicks + convergeTicks
                + openTicks + resultTicks + 12);
        int resultStart = total - resultTicks;
        int openStart = resultStart - openTicks;
        int convergeStart = openStart - convergeTicks;
        int orbitStart = convergeStart - orbitTicks;

        List<Entity> chests = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            final int idx = i;
            sched.laterTicks(i * 2, () -> {
                if (dead(player)) {
                    return;
                }
                double angle = angleOf(idx, n, 0.0);
                Vec3 pos = orbitPos(center, radius, angle);
                Entity chest = spawnChest(level, pos, blockIdOf(kind), idx == 0);
                if (chest != null) {
                    chests.add(chest);
                    if (cfg.animationParticlesEnabled) {
                        level.sendParticles(ParticleTypes.PORTAL,
                                pos.x, pos.y + 0.5, pos.z,
                                Math.min(8, cfg.animationMaxParticlesPerBurst),
                                0.25, 0.35, 0.25, 0.05);
                    }
                    sound(level, pos, SoundEvents.ENDER_EYE_LAUNCH, 0.6f, 1.2f + idx * 0.05f);
                }
            });
        }
        sound(level, center, SoundEvents.ENDER_EYE_LAUNCH, 1.0f, 1.0f);

        // ===== Pha 2: bay vòng quanh, tốc độ tăng dần =====
        int orbitSteps = 8;
        for (int step = 1; step <= orbitSteps; step++) {
            final int s = step;
            sched.laterTicks(orbitStart + step * (orbitTicks / orbitSteps), () -> {
                if (skip(player, level, anchor)) {
                    return;
                }
                double phase = (double) s / orbitSteps;
                double speed = 0.35 + 0.65 * phase; // tăng dần
                for (int i = 0; i < chests.size(); i++) {
                    Entity chest = chests.get(i);
                    if (chest == null || chest.isRemoved()) {
                        continue;
                    }
                    double angle = angleOf(i, n, phase * speed * Math.PI * 2.0);
                    Vec3 pos = orbitPos(center, radius * (1.0 - 0.15 * phase), angle);
                    chest.getInterpolation().interpolateTo(pos, player.getYRot() + s * 45.0f, 0.0f);
                }
                if (cfg.animationParticlesEnabled && s % 2 == 0) {
                    level.sendParticles(ParticleTypes.ENCHANT,
                            center.x, center.y, center.z,
                            Math.min(10, cfg.animationMaxParticlesPerBurst),
                            radius * 0.7, 0.4, radius * 0.7, 0.4);
                }
            });
        }

        // ===== Pha 3: hội tụ về điểm trước mặt người chơi, 7 rương phụ biến mất =====
        Vec3 front = center.add(direction(player).scale(1.6));
        for (int i = 0; i < n; i++) {
            final int idx = i;
            final boolean main = idx == 0;
            sched.laterTicks(convergeStart + idx * 2, () -> {
                if (skip(player, level, anchor)) {
                    return;
                }
                Entity chest = chests.get(idx);
                if (chest == null || chest.isRemoved()) {
                    return;
                }
                chest.getInterpolation().interpolateTo(front.add(0, main ? 0 : 0.02 * idx, 0),
                        player.getYRot(), 0.0f);
            });
            if (i > 0) {
                // rương phụ biến mất dần (poof) sau khi chạm điểm hội tụ
                sched.laterTicks(convergeStart + convergeTicks - 4 + idx, () -> {
                    Entity chest = chests.get(idx);
                    if (chest != null && !chest.isRemoved()) {
                        if (cfg.animationParticlesEnabled) {
                            level.sendParticles(ParticleTypes.POOF,
                                    front.x, front.y, front.z, 4, 0.2, 0.2, 0.2, 0.02);
                        }
                        chest.discard();
                    }
                });
            }
        }

        // ===== Pha 4: rương chính phát sáng + rung nhẹ + mở =====
        sched.laterTicks(openStart, () -> {
            if (skip(player, level, anchor) || chests.isEmpty()) {
                return;
            }
            Entity main = chests.get(0);
            if (main.isRemoved()) {
                return;
            }
            main.setGlowingTag(true);
            sound(level, front, SoundEvents.CHEST_OPEN, 1.0f, 0.8f);
        });
        for (int step = 1; step <= 4; step++) {
            final int s = step;
            sched.laterTicks(openStart + step * 3, () -> {
                if (skip(player, level, anchor)) {
                    return;
                }
                Entity main = chests.get(0);
                if (main == null || main.isRemoved()) {
                    return;
                }
                // rung nhẹ: lệch ngẫu nhiên nhỏ quanh điểm mở
                Vec3 jitter = front.add((level.random.nextDouble() - 0.5) * 0.08,
                        (level.random.nextDouble() - 0.5) * 0.05,
                        (level.random.nextDouble() - 0.5) * 0.08);
                main.getInterpolation().interpolateTo(jitter, player.getYRot() + s * 4.0f, 0.0f);
            });
        }
        sched.laterTicks(openStart + openTicks - 6, () -> {
            if (skip(player, level, anchor)) {
                return;
            }
            if (cfg.animationParticlesEnabled) {
                int burst = Math.min(cfg.animationMaxParticlesPerBurst, 30);
                level.sendParticles(ParticleTypes.END_ROD,
                        front.x, front.y + 0.6, front.z, burst, 0.45, 0.45, 0.45, 0.08);
                level.sendParticles(ParticleTypes.PORTAL,
                        front.x, front.y + 0.4, front.z, burst, 0.5, 0.35, 0.5, 0.5);
            }
        });

        // ===== Pha 5: hiển thị kết quả (+ reveal trứng/pet nếu trúng pet mới) =====
        final Entity[] itemHolder = new Entity[1];
        sched.laterTicks(resultStart, () -> {
            if (skip(player, level, anchor)) {
                return;
            }
            Vec3 itemPos = front.add(0, 1.1, 0);
            itemHolder[0] = spawnItem(level, itemPos, rewardIcon);
            if (itemHolder[0] != null) {
                itemHolder[0].getInterpolation().interpolateTo(itemPos.add(0, 0.25, 0), 0.0f, 0.0f);
            }
            sound(level, itemPos, SoundEvents.PLAYER_LEVELUP, 1.0f, isNewPet ? 1.4f : 1.0f);
            if (cfg.animationParticlesEnabled) {
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                        itemPos.x, itemPos.y, itemPos.z,
                        Math.min(20, cfg.animationMaxParticlesPerBurst), 0.4, 0.4, 0.4, 0.35);
            }
            if (revealDef != null && isNewPet && cfg.petRevealAnimationEnabled) {
                playEggReveal(level, player, front, revealDef, cfg, anchor);
            } else if (revealDef != null && isNewPet) {
                // Animation tắt: vẫn spawn pet thật (transaction đã chốt từ trước)
                GpPetController.spawn(player, revealDef);
            }
        });

        // ===== Kết thúc: dọn dẹp + trao thưởng + callback đúng một lần =====
        sched.laterTicks(total, () -> {
            clearPlaying(player.getUUID());
            cleanupAll(level, chests, itemHolder[0]);
            // Trao thưởng ĐÚNG LÚC này (sau khi quay xong) - không phát sớm nữa
            firePendingDelivery(player.getUUID());
            finish.run();
        });
    }

    // ================= Reveal trứng -> pet (4.5) =================

    /**
     * Trứng xuất hiện trước mặt người chơi, xoay + phát sáng + rung, nứt rồi
     * pet thật xuất hiện (transaction đã xác nhận trước đó) kèm lấp lánh.
     */
    private static void playEggReveal(ServerLevel level, ServerPlayer player, Vec3 base,
                                      GpPetRegistry.PetDef def, GpConfig cfg, Vec3 anchor) {
        var sched = RankQuestAPI.scheduler();
        if (sched == null) {
            GpPetController.spawn(player, def);
            return;
        }
        Vec3 eggPos = base.add(0, 0.9, 0);
        Entity egg = spawnItem(level, eggPos, eggIcon(def));
        if (egg != null) {
            for (int step = 1; step <= 6; step++) {
                final int s = step;
                sched.laterTicks(step * 4, () -> {
                    if (skip(player, level, anchor) || egg.isRemoved()) {
                        return;
                    }
                    egg.getInterpolation().interpolateTo(
                            eggPos.add((s % 2 == 0 ? 0.05 : -0.05), 0.02 * s, 0),
                            player.getYRot() + s * 60.0f, 0.0f);
                    if (cfg.animationParticlesEnabled && s >= 4) {
                        level.sendParticles(ParticleTypes.CRIT,
                                eggPos.x, eggPos.y, eggPos.z, 6, 0.2, 0.2, 0.2, 0.1);
                    }
                });
            }
            // Nứt: sound + nổ particle, trứng biến mất, pet thật xuất hiện
            sched.laterTicks(28, () -> {
                if (!egg.isRemoved()) {
                    egg.discard();
                }
                sound(level, eggPos, SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 0.7f);
                if (cfg.animationParticlesEnabled) {
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                            eggPos.x, eggPos.y, eggPos.z, 16, 0.35, 0.35, 0.35, 0.1);
                    level.sendParticles(ParticleTypes.END_ROD,
                            eggPos.x, eggPos.y + 0.3, eggPos.z,
                            Math.min(cfg.animationMaxParticlesPerBurst, 20), 0.4, 0.4, 0.4, 0.05);
                }
                if (!dead(player) && !skip(player, level, anchor)) {
                    GpPetController.spawn(player, def);
                }
            });
        } else {
            GpPetController.spawn(player, def);
        }
    }

    private static ItemStack eggIcon(GpPetRegistry.PetDef def) {
        try {
            var id = net.minecraft.resources.Identifier.parse("minecraft:sniffer_egg");
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(id);
            ItemStack stack = new ItemStack(item);
            stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                    Component.literal(def.rarity().color() + "✦ " + def.displayName() + " ✦")
                            .withStyle(s -> s.withItalic(false)));
            return stack;
        } catch (Exception e) {
            return new ItemStack(net.minecraft.world.item.Items.EGG);
        }
    }

    // ================= Helpers =================

    private static Runnable once(Runnable task) {
        if (task == null) {
            return () -> {
            };
        }
        AtomicBoolean done = new AtomicBoolean(false);
        return () -> {
            if (done.compareAndSet(false, true)) {
                try {
                    task.run();
                } catch (Throwable t) {
                    LOGGER.error("[GachaPet] loi callback sau animation: {}", t.toString());
                }
            }
        };
    }

    /** true = player đã offline (kết thúc sớm, phần thưởng đã lưu DB an toàn). */
    private static boolean dead(ServerPlayer player) {
        return player == null || player.hasDisconnected();
    }

    /** true = nên kết thúc sớm frame này (offline/chết/đổi world/đi quá xa). */
    private static boolean skip(ServerPlayer player, ServerLevel level, Vec3 anchor) {
        if (dead(player) || !player.isAlive()) {
            return true;
        }
        if (!(player.level() instanceof ServerLevel current) || current != level) {
            return true;
        }
        // Người chơi di chuyển quá xa khỏi điểm animation -> kết thúc sớm (thưởng đã lưu DB)
        return player.position().distanceToSqr(anchor) > 32.0 * 32.0;
    }

    /** Góc vị trí rương thứ i (phân bố đều + offset quay). */
    private static double angleOf(int index, int total, double offset) {
        return offset + index * (Math.PI * 2.0 / Math.max(1, total));
    }

    private static Vec3 orbitPos(Vec3 center, double radius, double angle) {
        return center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    private static Vec3 direction(ServerPlayer player) {
        Vec3 look = Vec3.directionFromRotation(player.getXRot(), player.getYRot());
        Vec3 flat = new Vec3(look.x, 0, look.z);
        return flat.lengthSqr() < 1.0E-4 ? new Vec3(0, 0, 1) : flat.normalize();
    }

    private static String blockIdOf(ChestKind kind) {
        return switch (kind) {
            case SHULKER -> "minecraft:shulker_box";
            case ENDER -> "minecraft:ender_chest";
            default -> "minecraft:chest";
        };
    }

    private static void cleanupAll(ServerLevel level, List<Entity> chests, Entity item) {
        for (Entity chest : chests) {
            if (chest != null && !chest.isRemoved()) {
                chest.discard();
            }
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

    /** BlockDisplay rương ảo (chest/shulker/ender chest) - không tạo block thật trong world. */
    private static Entity spawnChest(ServerLevel level, Vec3 pos, String blockId, boolean glowing) {
        try {
            CompoundTag nbt = new CompoundTag();
            nbt.putString("id", "minecraft:block_display");
            CompoundTag state = new CompoundTag();
            state.putString("Name", blockId);
            nbt.put("block_state", state);
            nbt.putString("billboard", "fixed");
            nbt.putBoolean("glowing", glowing);
            nbt.putBoolean("invulnerable", true);
            nbt.putBoolean("NoGravity", true);
            nbt.putString("CustomName", "{\"text\":\"§6✦ Rương Gacha ✦§r\"}");
            nbt.putBoolean("CustomNameVisible", false);
            nbt.put("brightness", brightness());
            nbt.put("transformation", transform(0.9f));
            Entity entity = EntityType.loadEntityRecursive(nbt, level,
                    EntitySpawnReason.COMMAND, EntityProcessorKeep.instance());
            if (entity == null) {
                return null;
            }
            entity.addTag(ANIM_TAG);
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
            // 1.21.11: item_display là STRING ("fixed"), không phải int 8 - dùng int gây spam
            // log "Failed to decode value '8' from field 'item_display': Not a string".
            nbt.putString("item_display", "fixed"); // FIXED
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
            entity.addTag(ANIM_TAG);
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

    /**
     * Transformation NBT dạng đầy đủ: quaternion IDENTITY dạng LIST 4 số [x,y,z,w].
     * <p>LƯU Ý (sửa lỗi serialization 1.21.11): format cũ {@code {quat:[...]}} KHÔNG còn
     * được chấp nhận — codec vanilla chỉ nhận list 4 float trực tiếp hoặc
     * {@code {axis:[..], angle:..}}. Format sai gây log "Serialization errors ... Failed
     * to decode value ... field 'transformation'" và animation mất scale/xoay.</p>
     */
    private static CompoundTag transform(float scale) {
        CompoundTag t = new CompoundTag();
        t.put("left_rotation", floats(0.0f, 0.0f, 0.0f, 1.0f));
        t.put("right_rotation", floats(0.0f, 0.0f, 0.0f, 1.0f));
        t.put("scale", floats(scale, scale, scale));
        t.put("translation", floats(0.0f, 0.0f, 0.0f));
        return t;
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
