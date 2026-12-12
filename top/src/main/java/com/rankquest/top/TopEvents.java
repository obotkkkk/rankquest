package com.rankquest.top;

import com.rankquest.api.RankQuestAPI;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Nhan su kien dem diem cho TOP: chan nuoi, nong dan, cau ca, dao block tu nhien.
 */
public final class TopEvents {

    private TopEvents() {
    }

    private static boolean isBot(String name) {
        try {
            return RankQuestAPI.permissions().isBot(name);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean ok(ServerPlayer player) {
        return player != null && !isBot(player.getName().getString());
    }

    // ---------------- chan nuoi: moi con non sinh ra +1 ----------------

    /** Goi tu mixin Animal#spawnChildFromBreeding. */
    public static void onBred(Animal parent, AgeableMob child) {
        if (parent == null || parent.level().isClientSide()) {
            return;
        }
        ServerPlayer cause = parent.getLoveCause();
        if (cause == null && child instanceof Animal animalChild) {
            cause = animalChild.getLoveCause();
        }
        if (cause == null) {
            // fallback: nguoi choi gan nhat trong 8 block
            var near = parent.level().getNearestPlayer(parent, 8.0);
            if (!(near instanceof ServerPlayer sp)) {
                return;
            }
            cause = sp;
        }
        if (!ok(cause)) {
            return;
        }
        TopModule.stats().addBreed(cause.getName().getString());
    }

    // ---------------- nong dan: thu hoach nong san +1 ----------------

    public static void onBlockBreak(ServerPlayer player, Level level, BlockPos pos, BlockState state) {
        if (!ok(player)) {
            return;
        }
        String name = player.getName().getString();
        Block block = state.getBlock();

        if (isCrop(block, state)) {
            TopModule.stats().addCrop(name);
            return; // nong san khong tinh vao dao
        }

        // chi tinh block tu nhien
        String key = PlacedBlocks.key(level.dimension().identifier().toString(),
                pos.getX(), pos.getY(), pos.getZ());
        if (PlacedBlocks.isPlaced(key)) {
            PlacedBlocks.forget(key);
            return;
        }
        TopModule.stats().addBlocks(name, 1);
    }

    private static boolean isCrop(Block block, BlockState state) {
        if (block instanceof CropBlock crop) {
            return crop.isMaxAge(state) || true; // be lua non van tinh la nong san
        }
        return block == Blocks.NETHER_WART || block == Blocks.COCOA || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.SUGAR_CANE || block == Blocks.BAMBOO || block == Blocks.MELON
                || block == Blocks.PUMPKIN || block == Blocks.CACTUS || block == Blocks.KELP
                || block == Blocks.KELP_PLANT || block == Blocks.SEA_PICKLE
                || block == Blocks.GLOW_LICHEN || block == Blocks.BROWN_MUSHROOM
                || block == Blocks.RED_MUSHROOM || block == Blocks.CHORUS_FLOWER;
    }

    // ---------------- cau ca: moi lan cau duoc do +1 ----------------

    /** Goi tu mixin FishingHook#retrieve khi cau duoc. */
    public static void onFishCaught(ServerPlayer player) {
        if (!ok(player)) {
            return;
        }
        TopModule.stats().addFish(player.getName().getString());
    }

    // ---------------- dat block: ghi nho de loai khoi TOP dao ----------------

    public static void onPlace(ServerPlayer player, Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return;
        }
        PlacedBlocks.mark(PlacedBlocks.key(level.dimension().identifier().toString(),
                pos.getX(), pos.getY(), pos.getZ()));
    }
}
