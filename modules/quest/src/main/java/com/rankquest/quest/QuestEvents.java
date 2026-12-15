package com.rankquest.quest;

import com.rankquest.util.NameKey;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Nguon tien do nhiem vu:
 * - MINE / FARMING: dao block.
 * - KILL: giet quai.
 * - MOVE: quang duong di chuyen (tich luy theo tick, ghi DB moi 5 giay).
 * - JUMP: so lan nhay (mixin LivingEntity.jumpFromGround).
 */
public final class QuestEvents {

    private static final String MOVE_TARGET = "minecraft:distance";
    private static final String JUMP_TARGET = "minecraft:jump";
    private static final int FLUSH_TICKS = 100; // 5 giay

    /** Vi tri truoc do (x, z) cua tung nguoi choi. */
    private static final Map<String, double[]> LAST_POS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> PENDING_MOVE = new ConcurrentHashMap<>();
    private static final Map<String, Integer> PENDING_JUMP = new ConcurrentHashMap<>();
    private static final Map<String, Double> MOVE_ACCUMULATOR = new ConcurrentHashMap<>();
    private static int tickCounter;

    private QuestEvents() {
    }

    public static int accumulateMove(String name, double distance) {
        if (name == null || distance <= 0.0) {
            return 0;
        }
        double accumulated = MOVE_ACCUMULATOR.merge(NameKey.of(name), distance, Double::sum);
        int wholeBlocks = (int) accumulated;
        if (wholeBlocks > 0) {
            MOVE_ACCUMULATOR.put(NameKey.of(name), accumulated - wholeBlocks);
        }
        return wholeBlocks;
    }

    public static void register() {
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) {
                return;
            }
            String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            QuestManager manager = RankQuestQuest.manager();
            if (manager == null) {
                return;
            }
            String name = serverPlayer.getName().getString();
            manager.addProgress(name, QuestType.MINE, blockId, 1);
            manager.addProgress(name, QuestType.FARMING, blockId, 1);
        });

        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((world, killer, killed, damageSource) -> {
            if (!(killer instanceof ServerPlayer serverPlayer)) {
                return;
            }
            QuestManager manager = RankQuestQuest.manager();
            if (manager == null) {
                return;
            }
            String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(killed.getType()).toString();
            manager.addProgress(serverPlayer.getName().getString(), QuestType.KILL, entityId, 1);
        });
    }

    /** Goi tu mixin: nguoi choi vua nhay. */
    public static void onJump(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        PENDING_JUMP.merge(serverPlayer.getName().getString(), 1, Integer::sum);
    }

    /** Goi moi tick: tich luy quang duong, dinh ky day vao DB. */
    public static void tick(MinecraftServer server) {
        tickCounter++;
        boolean flush = tickCounter % FLUSH_TICKS == 0;
        boolean sample = tickCounter % 5 == 0;

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            String name = player.getName().getString();
            double[] last = LAST_POS.get(name);
            double x = player.getX();
            double z = player.getZ();
            if (last == null) {
                LAST_POS.put(name, new double[]{x, z});
            } else {
                if (sample) {
                    double dx = x - last[0];
                    double dz = z - last[1];
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    // bo qua teleport / portal / xe
                    if (dist > 0.0 && dist < 16.0 && !player.isPassenger()) {
                        int blocks = accumulateMove(name, dist);
                        if (blocks > 0) PENDING_MOVE.merge(name, blocks, Integer::sum);
                    }
                }
                last[0] = x;
                last[1] = z;
            }
        }

        if (!flush) {
            return;
        }
        QuestManager manager = RankQuestQuest.manager();
        if (manager == null) {
            return;
        }
        PENDING_MOVE.forEach((name, amount) -> {
            if (amount > 0) {
                manager.addProgress(name, QuestType.MOVE, MOVE_TARGET, amount);
            }
        });
        PENDING_MOVE.clear();
        PENDING_JUMP.forEach((name, amount) -> {
            if (amount > 0) {
                manager.addProgress(name, QuestType.JUMP, JUMP_TARGET, amount);
            }
        });
        PENDING_JUMP.clear();
    }

    /** Goi khi nguoi choi thoat: day not phan con lai. */
    public static void flush(String name) {
        QuestManager manager = RankQuestQuest.manager();
        if (manager == null) {
            return;
        }
        Integer move = PENDING_MOVE.remove(name);
        if (move != null && move > 0) {
            manager.addProgress(name, QuestType.MOVE, MOVE_TARGET, move);
        }
        Integer jump = PENDING_JUMP.remove(name);
        if (jump != null && jump > 0) {
            manager.addProgress(name, QuestType.JUMP, JUMP_TARGET, jump);
        }
        LAST_POS.remove(name);
        MOVE_ACCUMULATOR.remove(name);
        manager.flushProgress(name);
    }
}
