package org.academy.internal.common.world.level.levelgen.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;

import java.util.Set;

/** The portion of a fragment actually placed in this chunk. The origin identifies the start chunk and floor. */
public record ImaginaryDistrictFragmentChunk(BlockPos origin, Set<BlockPos> poolCells, Set<BlockPos> protectedCells) {
    private static final Codec<Set<BlockPos>> POSITIONS = BlockPos.CODEC.listOf()
            .xmap(Set::copyOf, cells -> cells.stream().sorted().toList());

    public static final Codec<ImaginaryDistrictFragmentChunk> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("origin").forGetter(ImaginaryDistrictFragmentChunk::origin),
            POSITIONS.fieldOf("pool_cells").forGetter(ImaginaryDistrictFragmentChunk::poolCells),
            POSITIONS.optionalFieldOf("protected_cells", Set.of()).forGetter(ImaginaryDistrictFragmentChunk::protectedCells)
    ).apply(instance, ImaginaryDistrictFragmentChunk::new));

    public ImaginaryDistrictFragmentChunk(BlockPos origin, Set<BlockPos> poolCells) {
        this(origin, poolCells, Set.of());
    }

    public BlockPos center() {
        return origin.offset(8, 1, 8);
    }
}
