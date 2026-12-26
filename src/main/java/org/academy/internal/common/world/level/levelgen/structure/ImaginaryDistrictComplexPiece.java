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
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.academy.AcademyCraft;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.common.world.level.material.Fluids;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/** The modular fragment has its own piece ID so old structure starts retain their original footprint. */
final class ImaginaryDistrictComplexPiece extends StructurePiece {
    private final BlockPos origin;
    private final long seed;
    private final ImaginaryDistrictLayout.Plan plan;
    private volatile @Nullable Optional<ImaginaryDistrictComplexBlueprint> blueprint;

    ImaginaryDistrictComplexPiece(BlockPos origin, long seed, ImaginaryDistrictLayout.Plan plan) {
        super(ImaginaryDistrictStructures.COMPLEX_PIECE.get(), 0, ImaginaryDistrictComplexBlueprint.bounds(plan, origin));
        this.origin = origin;
        this.seed = seed;
        this.plan = plan;
    }

    ImaginaryDistrictComplexPiece(CompoundTag tag) {
        super(ImaginaryDistrictStructures.COMPLEX_PIECE.get(), tag);
        origin = tag.read("origin", BlockPos.CODEC).orElseThrow();
        seed = tag.getLongOr("layout_seed", 0L);
        plan = ImaginaryDistrictLayout.complex(origin.offset(8, 0, 8), seed);
    }

    @Override
    protected void addAdditionalSaveData(@NonNull StructurePieceSerializationContext context, CompoundTag tag) {
        tag.store("origin", BlockPos.CODEC, origin);
        tag.putLong("layout_seed", seed);
    }

    @Override
    public @NonNull BlockPos getLocatorPosition() {
        return origin.offset(8, 1, 8);
    }

    @Override
    public void postProcess(
            WorldGenLevel level, @NonNull StructureManager structures, @NonNull ChunkGenerator generator, @NonNull RandomSource random,
            @NonNull BoundingBox chunkBounds, @NonNull ChunkPos chunkPos, @NonNull BlockPos reference
    ) {
        if (!level.getLevel().dimension().equals(Level.OVERWORLD)) return;
        var chunk = level.getChunk(chunkPos.x(), chunkPos.z());
        if (chunk.getPersistedStatus().isOrAfter(ChunkStatus.FULL)
                || chunk.hasData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT)) return;
        var baked = blueprint(level).orElse(null);
        if (baked == null) return;
        var slice = baked.slice(chunkPos);
        if (slice.isEmpty()) return;

        boolean core = chunkPos.getMinBlockX() == origin.getX() && chunkPos.getMinBlockZ() == origin.getZ();
        var cursor = new BlockPos.MutableBlockPos();
        var valid = slice.stream().filter(column -> accepts(level, chunkBounds, cursor, column)).toList();
        if (valid.isEmpty() || (core && valid.size() != slice.size())) return;

        var quartz = Blocks.QUARTZ_BLOCK.defaultBlockState();
        var phaseIron = org.academy.internal.common.world.level.block.Blocks.PHASED_IRON.get().defaultBlockState();
        var field = org.academy.internal.common.world.level.block.Blocks.INERT_AIM_DIFFUSION_FIELD.get().defaultBlockState();
        var corePos = getLocatorPosition();
        var poolCells = new HashSet<BlockPos>();
        for (var column : valid) {
            var floor = column.floor();
            var footing = column.stairs() == null ? quartz
                    : Blocks.SMOOTH_QUARTZ_STAIRS.defaultBlockState().setValue(StairBlock.FACING, column.stairs());
            level.setBlock(floor.below(column.poolDepth()), footing, Block.UPDATE_CLIENTS);
            for (int dy = 1; dy <= column.clearance(); dy++) {
                cursor.set(floor.getX(), floor.getY() + dy, floor.getZ());
                BlockState state = cursor.equals(corePos) ? field : column.ironAt(dy) ? phaseIron : CAVE_AIR;
                level.setBlock(cursor, state, Block.UPDATE_CLIENTS);
            }
            for (int dy = 0; dy < column.poolDepth(); dy++) poolCells.add(floor.below(dy));
        }
        var liquid = Fluids.IMAG_PHASE.get().defaultFluidState().createLegacyBlock();
        for (var pos : poolCells.stream().sorted().toList()) {
            level.setBlock(pos, liquid, Block.UPDATE_CLIENTS);
            level.scheduleTick(pos, liquid.getFluidState().getType(), 0);
        }
        chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_FRAGMENT,
                Optional.of(new ImaginaryDistrictFragmentChunk(origin, Set.copyOf(poolCells))));
    }

    private Optional<ImaginaryDistrictComplexBlueprint> blueprint(WorldGenLevel level) {
        var result = blueprint;
        if (result != null) return result;
        synchronized (this) {
            result = blueprint;
            if (result == null) {
                var manager = level.getLevel().getStructureManager();
                result = ImaginaryDistrictComplexBlueprint.bake(plan, origin, seed,
                        module -> manager.get(module.id).map(template -> template.save(new CompoundTag())));
                blueprint = result;
                if (result.isEmpty()) AcademyCraft.LOGGER.warn("Unable to read modular Imaginary District at {}", origin);
            }
            return result;
        }
    }

    private static boolean accepts(WorldGenLevel level, BoundingBox bounds, BlockPos.MutableBlockPos cursor,
                                   ImaginaryDistrictComplexBlueprint.Column column) {
        var floor = column.floor();
        var bottom = floor.below(column.poolDepth());
        var top = floor.above(column.clearance());
        if (!bounds.isInside(bottom) || !bounds.isInside(top)) return false;
        for (int y = bottom.getY(); y <= top.getY(); y++) {
            var state = level.getBlockState(cursor.set(floor.getX(), y, floor.getZ()));
            if (state.hasBlockEntity() || state.is(Blocks.BEDROCK) || !state.getFluidState().isEmpty()) return false;
        }
        return true;
    }
}
