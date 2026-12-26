package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeIds;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.academy.api.common.ability.program.ProgramValueTypes.FACTOR;
import static org.academy.api.common.ability.program.ProgramValueTypes.VECTOR;

public final class PrecisionDisplacementSmoke {
    private PrecisionDisplacementSmoke() {
    }

    public static Runnable start(ServerPlayer player) {
        var system = AbilitySystemServer.getSystem(player);
        for (var skill : List.of(Skills.VECTOR_ACCEL.get(), Skills.KINETIC_ENERGY_APPLIED.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(player.getUUID(), skill.getKeyString());
        }
        DestroyBlocksSetting.setDestroyBlocksEnabled(player, true);
        DestroyBlocksSetting.setSkillDestroyBlocksEnabled(player, Skills.KINETIC_ENERGY_APPLIED.get(), true);
        var level = player.level();
        var block = player.blockPosition().offset(0, 16, -3);
        var destination = block.offset(2, 0, 0);
        var initialBlock = level.getBlockState(block);
        var initialDestination = level.getBlockState(destination);
        var standBase = block.offset(0, 0, 6);
        var start = Vec3.atBottomCenterOf(standBase);
        var floor = new HashMap<BlockPos, BlockState>();
        for (int offset = -1; offset <= 5; offset++) {
            var tile = standBase.offset(offset, -1, 0);
            floor.put(tile, level.getBlockState(tile));
            level.setBlock(tile, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        var entity = new ArmorStand(level, start.x, start.y, start.z);
        check(level.addFreshEntity(entity), "Displacement fixture could not spawn");
        level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(destination, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);

        var transaction = ProgramActionTransaction.sequential();
        var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(),
                new ProgramExecutionFrame(transaction, new ServerAcceleratorProgramRuntime(player)));
        var type = AcceleratorProgramNodeIds.DISPLACE_TARGET;
        var definition = AbilityProgramDefinitions.require(AcceleratorProgramNodeCatalog.ACCELERATOR);
        @SuppressWarnings("unchecked")
        var executor = (ProgramNodeExecutor<AcceleratorProgramNodeCatalog.DisplacementConfiguration>)
                Objects.requireNonNull(definition.executors().find(type));
        var configuration = new AcceleratorProgramNodeCatalog.DisplacementConfiguration(0);
        context.enterNode(1, type);
        executor.execute(context, configuration, inputs(new ProgramFactor.Entity(entity.getUUID())));
        context.enterNode(2, type);
        executor.execute(context, configuration, inputs(new ProgramFactor.Vector(
                new ProgramVector(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5))));
        var result = transaction.commit();
        check(result.successful(), "Displacement did not commit: " + result.cause());
        transaction.release();

        return () -> {
            try {
                check(entity.position().distanceTo(start.add(4, 0, 0)) < 0.2,
                        "Unexpected entity movement: " + entity.position().subtract(start));
                check(level.getBlockState(block).isAir() && level.getBlockState(destination).is(Blocks.STONE),
                        "Block did not move two cells along the direction");
            } finally {
                entity.discard();
                floor.forEach((tile, state) -> level.setBlock(tile, state, Block.UPDATE_CLIENTS));
                level.setBlock(block, initialBlock, Block.UPDATE_CLIENTS);
                level.setBlock(destination, initialDestination, Block.UPDATE_CLIENTS);
            }
        };
    }

    private static ProgramInputView inputs(ProgramFactor target) {
        return new ProgramInputView(Map.of(
                "target", List.of(new ProgramValue<>(FACTOR, target)),
                "direction", List.of(new ProgramValue<>(VECTOR, new ProgramVector(7, 0, 0)))));
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new IllegalStateException(detail);
    }
}
