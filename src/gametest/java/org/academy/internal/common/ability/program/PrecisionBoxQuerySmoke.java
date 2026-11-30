package org.academy.internal.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramVector;

import java.util.List;

public final class PrecisionBoxQuerySmoke {
    private PrecisionBoxQuerySmoke() {
    }

    public static void verify(ServerPlayer player) {
        var level = player.level();
        var block = player.blockPosition().above(5);
        var air = block.east();
        var center = new ProgramVector(block.getX() + .5, block.getY() + .5, block.getZ() + .5);
        var previous = level.getBlockState(block);
        var previousAir = level.getBlockState(air);
        var inside = new ArmorStand(level, center.x(), center.y(), center.z());
        var outside = new ArmorStand(level, center.x() + 1, center.y(), center.z());
        try {
            check(level.addFreshEntity(inside) && level.addFreshEntity(outside), "Entity fixture could not spawn");
            level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(air, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            var other = center.add(new ProgramVector(-.25, -.25, -.25));
            var blocks = ProgramFactorBoxQuery.run(player, "block", false, center, other);
            check(blocks.equals(List.of(new ProgramFactor.Vector(center))), "Box omitted or duplicated its boundary block");
            var airCenter = center.add(new ProgramVector(1, 0, 0));
            check(ProgramFactorBoxQuery.run(player, "block", true, airCenter, center)
                    .equals(List.of(new ProgramFactor.Vector(center), new ProgramFactor.Vector(airCenter))),
                    "Air toggle did not return solid and empty cells together");
            check(ProgramFactorBoxQuery.run(player, "block", false, center, airCenter)
                    .equals(List.of(new ProgramFactor.Vector(center))), "Block query included an empty cell");
            var entities = ProgramFactorBoxQuery.run(player, "entity", true, center, other);
            check(entities.contains(new ProgramFactor.Entity(inside.getUUID()))
                    && !entities.contains(new ProgramFactor.Entity(outside.getUUID())), "Incorrect entity boundary inclusion");
            var distant = new ProgramVector(player.getX() + 24.01, player.getY(), player.getZ());
            try {
                ProgramFactorBoxQuery.run(player, "entity", false, center, distant);
                throw new IllegalStateException("Accelerator accepted a box corner beyond 24 blocks");
            } catch (IllegalArgumentException expected) {
                // Out-of-range queries fail before reading the world.
            }
        } finally {
            inside.discard();
            outside.discard();
            level.setBlock(block, previous, Block.UPDATE_CLIENTS);
            level.setBlock(air, previousAir, Block.UPDATE_CLIENTS);
        }
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
