package org.academy.internal.common.world.level.levelgen.structure;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.jspecify.annotations.NonNull;

import java.util.Optional;
import java.util.function.Predicate;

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
    public @NonNull StructureStart generate(
            @NonNull Holder<Structure> selected, ResourceKey<Level> dimension, @NonNull RegistryAccess registries,
            @NonNull ChunkGenerator generator, @NonNull BiomeSource biomeSource, @NonNull RandomState randomState,
            @NonNull StructureTemplateManager templates, long seed, @NonNull ChunkPos start, int references,
            @NonNull LevelHeightAccessor height, @NonNull Predicate<Holder<Biome>> validBiome
    ) {
        if (!dimension.equals(Level.OVERWORLD)) return StructureStart.INVALID_START;
        return super.generate(selected, dimension, registries, generator, biomeSource, randomState,
                templates, seed, start, references, height, validBiome);
    }

    @Override
    protected @NonNull Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        if (context.chunkGenerator() instanceof FlatLevelSource) return Optional.empty();
        var start = context.chunkPos();
        int x = start.getMinBlockX();
        int z = start.getMinBlockZ();
        var zeroOrigin = new BlockPos(x, 0, z);
        long layoutSeed = context.random().nextLong();
        var prototype = ImaginaryDistrictLayout.complex(zeroOrigin.offset(8, 0, 8), layoutSeed);
        var bounds = ImaginaryDistrictTemplatePiece.bounds(prototype);
        int minimum = Math.max(context.heightAccessor().getMinY() + 12 - bounds.minY(), PREFERRED_MIN_Y);
        int maximum = Math.min(context.heightAccessor().getMaxY() - bounds.maxY() - 1, PREFERRED_MAX_Y);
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
    public @NonNull StructureType<?> type() {
        return ImaginaryDistrictStructures.FRAGMENT.get();
    }
}
