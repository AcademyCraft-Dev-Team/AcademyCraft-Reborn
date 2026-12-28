package org.academy.internal.common.world.level.levelgen.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.material.Fluids;
import org.jspecify.annotations.NonNull;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

final class ImaginaryDistrictFragmentPiece extends StructurePiece {
    private static final int LAYOUT_VERSION = 1;

    private final BlockPos origin;
    private final long layoutSeed;
    private final int layoutVersion;

    ImaginaryDistrictFragmentPiece(BlockPos origin, long layoutSeed) {
        super(ImaginaryDistrictStructures.FRAGMENT_PIECE.get(), 0, ImaginaryDistrictFragmentLayout.bounds(origin));
        this.origin = origin;
        this.layoutSeed = layoutSeed;
        layoutVersion = LAYOUT_VERSION;
    }

    ImaginaryDistrictFragmentPiece(CompoundTag tag) {
        super(ImaginaryDistrictStructures.FRAGMENT_PIECE.get(), tag);
        origin = tag.read("origin", BlockPos.CODEC).orElseThrow();
        layoutSeed = tag.getLongOr("layout_seed", 0L);
        layoutVersion = tag.getIntOr("layout_version", LAYOUT_VERSION);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.store("origin", BlockPos.CODEC, origin);
        tag.putLong("layout_seed", layoutSeed);
        tag.putInt("layout_version", layoutVersion);
    }

    @Override
    public @NonNull BlockPos getLocatorPosition() {
        return origin.offset(8, 1, 8);
    }

    @Override
    public void postProcess(
            @NonNull WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
            @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunkPos, @NonNull BlockPos reference
    ) {
        if (layoutVersion != LAYOUT_VERSION || !level.getLevel().dimension().equals(Level.OVERWORLD)) return;
        var chunk = level.getChunk(chunkPos.x(), chunkPos.z());
        if (chunk.hasData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT)) return;

        var layout = new ImaginaryDistrictFragmentLayout(layoutSeed);
        int minX = Math.max(chunkBounds.minX(), boundingBox.minX());
        int maxX = Math.min(chunkBounds.maxX(), boundingBox.maxX());
        int minZ = Math.max(chunkBounds.minZ(), boundingBox.minZ());
        int maxZ = Math.min(chunkBounds.maxZ(), boundingBox.maxZ());
        var poolCells = new HashSet<BlockPos>();
        boolean placed = false;
        // Preflight the start chunk as a unit. A rejected fringe column can keep its natural rock.
        boolean core = chunkPos.getMinBlockX() == origin.getX() && chunkPos.getMinBlockZ() == origin.getZ();
        var cursor = new BlockPos.MutableBlockPos();
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                int localX = x - origin.getX();
                int localZ = z - origin.getZ();
                if (!layout.includes(localX, localZ)) continue;
                int depth = layout.poolDepth(localX, localZ);
                int ceiling = origin.getY() + layout.clearance(localX, localZ);
                if (core && isColumnBlocked(level, cursor, x, z, origin.getY() - depth, ceiling + 1)) return;
            }
        }
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                int localX = x - origin.getX();
                int localZ = z - origin.getZ();
                if (!layout.includes(localX, localZ)) continue;
                int floor = origin.getY();
                int depth = layout.poolDepth(localX, localZ);
                int ceiling = floor + layout.clearance(localX, localZ);
                if (!core && isColumnBlocked(level, cursor, x, z, floor, ceiling + 1)) continue;
                for (int y = floor + 1; y <= ceiling; y++) {
                    level.setBlock(cursor.set(x, y, z), CAVE_AIR, Block.UPDATE_CLIENTS);
                }
                level.setBlock(cursor.set(x, floor - depth, z), Blocks.QUARTZ_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                var iron = org.academy.internal.common.world.level.block.Blocks.PHASED_IRON.get().defaultBlockState();
                for (int y = 1; y <= layout.ruinHeight(localX, localZ); y++) {
                    level.setBlock(cursor.set(x, floor + y, z), iron, Block.UPDATE_CLIENTS);
                }
                for (int y = floor - depth + 1; y <= floor; y++) poolCells.add(new BlockPos(x, y, z));
                placed = true;
            }
        }
        if (!placed) return;
        BlockState liquid = Fluids.IMAG_PHASE.get().defaultFluidState().createLegacyBlock();
        for (var poolCell : poolCells.stream().sorted().toList()) {
            level.setBlock(poolCell, liquid, Block.UPDATE_CLIENTS);
            level.scheduleTick(poolCell, liquid.getFluidState().getType(), 0);
        }
        if (core) {
            var field = org.academy.internal.common.world.level.block.Blocks.INERT_AIM_DIFFUSION_FIELD.get();
            level.setBlock(getLocatorPosition(), field.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT,
                Optional.of(new ImaginaryDistrictFragmentChunk(origin, Set.copyOf(poolCells))));
    }

    private static boolean isColumnBlocked(
            WorldGenLevel level, BlockPos.MutableBlockPos cursor, int x, int z, int minY, int maxY
    ) {
        for (int y = minY; y <= maxY; y++) {
            var state = level.getBlockState(cursor.set(x, y, z));
            if (state.hasBlockEntity() || state.is(Blocks.BEDROCK) || !state.getFluidState().isEmpty()) return true;
        }
        return false;
    }
}
