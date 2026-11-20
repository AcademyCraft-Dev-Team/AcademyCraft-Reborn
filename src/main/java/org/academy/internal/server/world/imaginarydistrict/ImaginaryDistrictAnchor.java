package org.academy.internal.server.world.imaginarydistrict;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;

public record ImaginaryDistrictAnchor(BlockPos wall, Direction outward, long seed) {
    public static final Codec<ImaginaryDistrictAnchor> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("wall").forGetter(ImaginaryDistrictAnchor::wall),
            Direction.CODEC.fieldOf("outward").forGetter(ImaginaryDistrictAnchor::outward),
            Codec.LONG.fieldOf("seed").forGetter(ImaginaryDistrictAnchor::seed)
    ).apply(instance, ImaginaryDistrictAnchor::new));

    public BlockPos landing() {
        return wall.relative(outward);
    }

    public static boolean safeLanding(BlockGetter level, BlockPos position) {
        BlockPos floor = position.below();
        return level.getBlockState(position).isAir() && level.getBlockState(position.above()).isAir()
                && level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP);
    }

    public static boolean acceptsWall(BlockGetter level, BlockPos wall, Direction outward) {
        if (!outward.getAxis().isHorizontal() || !safeLanding(level, wall.relative(outward))) return false;
        Direction side = outward.getClockWise();
        for (int x = -1; x <= 1; x++) {
            for (int y = 0; y <= 2; y++) {
                BlockPos face = wall.relative(side, x).above(y);
                BlockPos front = face.relative(outward);
                if (!level.getBlockState(face).isFaceSturdy(level, face, outward)
                        || !level.getBlockState(front).isAir()) return false;
            }
        }
        return true;
    }
}
