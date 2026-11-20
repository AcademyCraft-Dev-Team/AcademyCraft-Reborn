package org.academy.internal.common.world.level.levelgen.feature;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
import org.academy.internal.common.attachment.AttachmentTypes;
import org.academy.internal.server.config.GenericConfig;
import org.academy.internal.server.world.imaginarydistrict.ImaginaryDistrictAnchor;

import java.util.Optional;

final class ImaginaryDistrictFeature extends Feature<NoneFeatureConfiguration> {
    private static final int MIN_Y = -48;
    private static final int MAX_Y = -20;

    ImaginaryDistrictFeature(Codec<NoneFeatureConfiguration> codec) {
        super(codec);
    }

    @Override
    public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
        var world = context.level();
        var level = world.getLevel();
        if (!level.dimension().equals(Level.OVERWORLD) || level.isFlat()) return false;
        var config = level.getServer().getAcademyCraftServerConfig().<GenericConfig>getConfig(GenericConfig.KEY).worldgen;
        var chunkPos = new ChunkPos(SectionPos.blockToSectionCoord(context.origin().getX()),
                SectionPos.blockToSectionCoord(context.origin().getZ()));
        var random = ImaginaryDistrictSpacing.candidate(world.getSeed(), chunkPos, config.imaginaryDistrictRegionChunks,
                config.imaginaryDistrictCandidateChance);
        if (random == null) return false;

        var chunk = world.getChunk(chunkPos.x(), chunkPos.z());
        if (chunk.hasData(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR)) return false;
        int start = random.nextInt(100);
        int startY = random.nextInt(MAX_Y - MIN_Y + 1);
        for (int i = 0; i < 100; i++) {
            int column = (start + i * 37) % 100;
            int x = chunkPos.getMinBlockX() + 3 + column % 10;
            int z = chunkPos.getMinBlockZ() + 3 + column / 10;
            for (int dy = 0; dy <= MAX_Y - MIN_Y; dy++) {
                int y = MIN_Y + (startY + dy) % (MAX_Y - MIN_Y + 1);
                var wall = new BlockPos(x, y, z);
                if (chunk.getBlockState(wall).isAir()) continue;
                for (Direction outward : Direction.Plane.HORIZONTAL) {
                    if (!ImaginaryDistrictAnchor.acceptsWall(chunk, wall, outward)) continue;
                    var anchor = new ImaginaryDistrictAnchor(wall, outward, random.nextLong());
                    chunk.setData(AttachmentTypes.IMAGINARY_DISTRICT_ANCHOR, Optional.of(anchor));
                    return true;
                }
            }
        }
        return false;
    }
}
