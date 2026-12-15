package org.academy.internal.server.time;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.academy.internal.common.structure.space.NativeStructureDimensions;
import org.academy.internal.common.structure.transaction.PayloadIsolation;
import org.academy.internal.common.world.level.block.ImaginaryDistrictPhase;
import org.academy.internal.common.world.level.block.entity.RealShapingOrigins;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/** A deliberately small set of cells whose state can be restored without running gameplay hooks. */
record TemporalBlockImage(BlockState state, @Nullable CompoundTag data) {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
    private static final Set<String> DISPLAY_KEYS = Set.of("id", "x", "y", "z", "components",
            "patterns", "CustomName", "front_text", "back_text", "is_waxed");

    static boolean protectedCell(ServerLevel level, BlockPos pos) {
        return NativeStructureDimensions.isStorageLevel(level.dimension())
                || PayloadIsolation.locked(level, pos) || ImaginaryDistrictPhase.isProtected(level, pos)
                || RealShapingOrigins.get(level, pos) != null || ErodedBlocks.at(level, pos) != null;
    }

    static boolean supported(BlockState state) {
        var block = state.getBlock();
        if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")) return false;
        // Avoid containers, movable/multipart blocks, and harvest interactions not represented by block drops.
        return block.getClass() == Block.class || block instanceof AirBlock || block instanceof TransparentBlock
                || block instanceof RotatedPillarBlock || block instanceof GrassBlock || block instanceof SlabBlock
                || block instanceof StairBlock || block instanceof FenceBlock || block instanceof FenceGateBlock
                || block instanceof WallBlock || block instanceof IronBarsBlock || block instanceof TrapDoorBlock
                || block instanceof DropExperienceBlock || block instanceof RedStoneOreBlock
                || block instanceof LeverBlock || block instanceof ButtonBlock || block instanceof PressurePlateBlock
                || block instanceof WeightedPressurePlateBlock || block instanceof PoweredBlock
                || block instanceof RedStoneWireBlock || block instanceof RepeaterBlock
                || block instanceof TorchBlock || block instanceof RedstoneLampBlock
                || block instanceof LeavesBlock || block instanceof CropBlock
                || block instanceof SignBlock || block instanceof AbstractBannerBlock;
    }

    static @Nullable TemporalBlockImage capture(ServerLevel level, BlockPos pos, BlockState state) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || !supported(state) || protectedCell(level, pos)
                || !state.isAir() && state.getDestroySpeed(level, pos) < 0) return null;
        if (!state.hasBlockEntity()) return new TemporalBlockImage(state, null);
        // The section already contains the new state. Never promote a pending block entity against it.
        var entity = chunk.getBlockEntities().get(pos);
        if (entity == null || entity.isRemoved() || entity.getBlockState() != state || !entity.components().isEmpty()) return null;
        var type = entity.getType();
        if (type != BlockEntityTypes.BANNER && type != BlockEntityTypes.SIGN && type != BlockEntityTypes.HANGING_SIGN) {
            return null;
        }
        if (entity instanceof SignBlockEntity sign && !plainSign(sign)) return null;
        var data = entity.saveWithFullMetadata(level.registryAccess());
        if (!DISPLAY_KEYS.containsAll(data.keySet()) || data.sizeInBytes() > 16 * 1024) return null;
        return new TemporalBlockImage(state, data);
    }

    private static boolean plainSign(SignBlockEntity sign) {
        if (sign.getPlayerWhoMayEdit() != null) return false;
        for (var text : new SignText[]{sign.getFrontText(), sign.getBackText()}) {
            for (int i = 0; i < 4; i++) {
                if (text.getMessage(i, false).getStyle().getClickEvent() != null
                        || text.getMessage(i, true).getStyle().getClickEvent() != null) return false;
            }
        }
        return true;
    }

    int bytes() {
        return data == null ? 0 : data.sizeInBytes();
    }

    static @Nullable TemporalBlockImage current(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : capture(level, pos, chunk.getBlockState(pos));
    }

    boolean matches(ServerLevel level, BlockPos pos) {
        return equals(current(level, pos));
    }

    boolean restore(ServerLevel level, BlockPos pos) {
        if (!level.isUnobstructed(state, pos, CollisionContext.empty())) return false;
        var display = data == null ? null : BlockEntity.loadStatic(pos, state, data, level.registryAccess());
        if (data != null && (display == null || !data.equals(display.saveWithFullMetadata(level.registryAccess())))) {
            return false;
        }
        if (level.getBlockState(pos) != state && !level.setBlock(pos, state, FLAGS)) return false;
        if (display != null) {
            if (level.getBlockState(pos) != state) return false;
            level.setBlockEntity(display);
            level.blockEntityChanged(pos);
            level.sendBlockUpdated(pos, state, state, FLAGS);
        }
        return matches(level, pos);
    }
}
