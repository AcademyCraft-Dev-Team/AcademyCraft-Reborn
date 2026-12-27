package org.academy.internal.common.world.level.levelgen.structure;

import net.neoforged.neoforge.server.ServerLifecycleHooks;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;

import java.util.Optional;

final class ImaginaryDistrictFragmentStructure extends Structure {
    static final MapCodec<ImaginaryDistrictFragmentStructure> CODEC =
            simpleCodec(ImaginaryDistrictFragmentStructure::new);
    private static final int PREFERRED_MIN_Y = -48;
    private static final int PREFERRED_MAX_Y = -20;
    private static final int MIN_COVER = 12;

    private ImaginaryDistrictFragmentStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        if (context.chunkGenerator() instanceof FlatLevelSource) return Optional.empty();
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && context.chunkGenerator() != server.overworld().getChunkSource().getGenerator()) {
            return Optional.empty();
        }
        var start = context.chunkPos();
        int x = start.getMinBlockX();
        int z = start.getMinBlockZ();
        var zeroOrigin = new BlockPos(x, 0, z);
        long layoutSeed = context.random().nextLong();
        var prototype = ImaginaryDistrictLayout.complex(zeroOrigin.offset(8, 0, 8), layoutSeed);
        var bounds = ImaginaryDistrictTemplatePiece.bounds(prototype);
        int minimum = Math.max(context.heightAccessor().getMinBuildHeight() + 12 - bounds.minY(), PREFERRED_MIN_Y);
        int maximum = Math.min((context.heightAccessor().getMaxBuildHeight() - 1) - bounds.maxY() - 1, PREFERRED_MAX_Y);
        for (int sampleZ : new int[]{bounds.minZ(), z + 8, bounds.maxZ()}) {
            for (int sampleX : new int[]{bounds.minX(), x + 8, bounds.maxX()}) {
                int surface = context.chunkGenerator().getBaseHeight(sampleX, sampleZ, Heightmap.Types.WORLD_SURFACE_WG,
                        context.heightAccessor(), context.randomState());
                maximum = Math.min(maximum, surface - MIN_COVER - bounds.maxY());
            }
        }
        if (maximum < minimum) return Optional.empty();

        int initialY = context.random().nextInt(minimum, maximum + 1);
        var centerColumn = context.chunkGenerator().getBaseColumn(x + 8, z + 8,
                context.heightAccessor(), context.randomState());
        for (int offset = 0; offset <= maximum - minimum; offset++) {
            int floor = minimum + (initialY - minimum + offset) % (maximum - minimum + 1);
            if (!centerColumn.getBlock(floor - 2).getFluidState().isEmpty()
                    || !centerColumn.getBlock(floor + 3).getFluidState().isEmpty()) continue;
            var origin = new BlockPos(x, floor, z);
            var plan = ImaginaryDistrictLayout.complex(origin.offset(8, 0, 8), layoutSeed);
            return Optional.of(new GenerationStub(origin.offset(8, 1, 8),
                    builder -> builder.addPiece(new ImaginaryDistrictTemplatePiece(origin, layoutSeed, plan))));
        }
        return Optional.empty();
    }

    @Override
    public StructureType<?> type() {
        return ImaginaryDistrictStructures.FRAGMENT.get();
    }
}
