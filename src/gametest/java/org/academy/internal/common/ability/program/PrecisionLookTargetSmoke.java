package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramInputView;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeCatalog;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;
import org.academy.internal.common.ability.program.registry.ProgramNodeExecutor;
import org.academy.internal.common.ability.teleport.program.ServerTeleportProgramRuntime;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.academy.api.common.ability.program.ProgramValueTypes.FACTOR;
import static org.academy.api.common.ability.program.ProgramValueTypes.FLOAT;
import static org.academy.api.common.ability.program.ProgramValueTypes.VECTOR;

public final class PrecisionLookTargetSmoke {
    private PrecisionLookTargetSmoke() {
    }

    public static void verify(ServerPlayer player) {
        var level = player.level();
        var position = player.position();
        var yaw = player.getYRot();
        var pitch = player.getXRot();
        var headYaw = player.getYHeadRot();
        var start = Vec3.atBottomCenterOf(player.blockPosition().above(12));
        player.snapTo(start.x, start.y, start.z, -90, 0);
        player.setYHeadRot(-90);
        var eye = player.getEyePosition();
        var block = BlockPos.containing(eye.add(6, 0, 0));
        var previous = level.getBlockState(block);
        var target = new ArmorStand(level, eye.x + 3, eye.y - 1, eye.z);
        try {
            level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            check(level.addFreshEntity(target), "Look target fixture could not spawn");
            var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(),
                    new ProgramExecutionFrame(ProgramActionTransaction.sequential(), new ServerAcceleratorProgramRuntime(player)));
            var look = executor("factor_look_target");
            var raycast = executor("factor_raycast");
            var defaultInputs = new ProgramInputView(Map.of());
            var explicitInputs = new ProgramInputView(Map.of(
                    "entity", List.of(new ProgramValue<>(FACTOR, new ProgramFactor.Entity(player.getUUID()))),
                    "radius", List.of(new ProgramValue<>(FLOAT, 64.0))));
            var expectedBlock = new ProgramFactor.Vector(new ProgramVector(block.getX() + .5, block.getY() + .5, block.getZ() + .5));
            var expectedEntity = new ProgramFactor.Entity(target.getUUID());
            check(query(look, context, "entity", defaultInputs).equals(expectedEntity), "Default look query missed the entity");
            check(query(look, context, "block", defaultInputs).equals(expectedBlock), "Default look query missed the block");
            check(query(look, context, "entity", explicitInputs).equals(expectedEntity), "Explicit player look query missed the entity");
            check(query(look, context, "block", explicitInputs).equals(expectedBlock), "Explicit player look query missed the block");
            check(query(raycast, context, "block", new ProgramInputView(Map.of(
                    "position", List.of(new ProgramValue<>(VECTOR, new ProgramVector(eye.x, eye.y, eye.z))),
                    "direction", List.of(new ProgramValue<>(VECTOR, new ProgramVector(1, 0, 0))),
                    "radius", List.of(new ProgramValue<>(FLOAT, 64.0))))).equals(expectedBlock), "Bounded raycast missed the block");
            verifyUnitDirections(context, player);
        } finally {
            target.discard();
            level.setBlock(block, previous, Block.UPDATE_CLIENTS);
            player.snapTo(position.x, position.y, position.z, yaw, pitch);
            player.setYHeadRot(headYaw);
        }
    }

    public static void verifyTeleportQueryRange(ServerPlayer player) {
        var level = player.level();
        var system = AbilitySystemServer.getSystem(player);
        var category = system.getPlayerAbilityCategory(player.getUUID());
        var original = player.position();
        float yaw = player.getYRot(), pitch = player.getXRot(), headYaw = player.getYHeadRot();
        var start = new Vec3(player.blockPosition().getX() + .5, level.getMaxY() - 6, player.blockPosition().getZ() + .5);
        player.snapTo(start.x, start.y, start.z, -90, 0);
        player.setYHeadRot(-90);
        var eye = player.getEyePosition();
        var block = BlockPos.containing(eye.add(50, 0, 0));
        var previous = level.getBlockState(block);
        var target = new ArmorStand(level, eye.x + 48, eye.y - 1, eye.z);
        try {
            system.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.TELEPORT.get());
            level.setBlock(block, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            check(level.addFreshEntity(target), "Teleport range fixture could not spawn");
            var context = new ProgramVmContext(level.getGameTime(), new HashMap<>(), new HashMap<>(),
                    new ProgramExecutionFrame(ProgramActionTransaction.sequential(), new ServerTeleportProgramRuntime(player)));
            var expectedEntity = new ProgramFactor.Entity(target.getUUID());
            var expectedBlock = new ProgramFactor.Vector(new ProgramVector(block.getX() + .5, block.getY() + .5, block.getZ() + .5));
            var defaults = new ProgramInputView(Map.of());
            check(query(executor("factor_look_target"), context, "entity", defaults).equals(expectedEntity),
                    "Default Teleport view missed an entity beyond 32 blocks");
            check(query(executor("factor_look_target"), context, "block", defaults).equals(expectedBlock),
                    "Default Teleport view missed a block beyond 32 blocks");
            var center = new ProgramValue<>(VECTOR, new ProgramVector(start.x, start.y, start.z));
            var scan = new ProgramInputView(Map.of("position", List.of(center)));
            var fullScan = new ProgramInputView(Map.of("position", List.of(center),
                    "radius", List.of(new ProgramValue<>(FLOAT, 64.0))));
            var shortScan = new ProgramInputView(Map.of(
                    "position", List.of(center),
                    "radius", List.of(new ProgramValue<>(FLOAT, 16.0))));
            var nearby = executor("factor_nearby");
            check(((ProgramFactor.Collection) query(nearby, context, "entity", scan)).values().contains(expectedEntity),
                    "Default Teleport scan missed a distant entity");
            check(((ProgramFactor.Collection) query(nearby, context, "block", scan)).values().contains(expectedBlock),
                    "Default Teleport scan missed a distant block");
            check(((ProgramFactor.Collection) query(nearby, context, "entity", fullScan)).values().contains(expectedEntity),
                    "Explicit 64-block Teleport scan missed a distant entity");
            check(((ProgramFactor.Collection) query(nearby, context, "block", fullScan)).values().contains(expectedBlock),
                    "Explicit 64-block Teleport scan missed a distant block");
            check(!((ProgramFactor.Collection) query(nearby, context, "entity", shortScan)).values().contains(expectedEntity),
                    "Explicit 16-block scan ignored its input");
            check(!((ProgramFactor.Collection) query(nearby, context, "block", shortScan)).values().contains(expectedBlock),
                    "Explicit 16-block block scan ignored its input");
        } finally {
            target.discard();
            level.setBlock(block, previous, Block.UPDATE_CLIENTS);
            player.snapTo(original.x, original.y, original.z, yaw, pitch);
            player.setYHeadRot(headYaw);
            system.setPlayerAbilityCategory(player.getUUID(), category);
        }
    }

    private static void verifyUnitDirections(ProgramVmContext context, ServerPlayer player) {
        var definition = AbilityProgramDefinitions.require(AcceleratorProgramNodeCatalog.ACCELERATOR);
        var executor = definition.executors();
        var inputs = new ProgramInputView(Map.of("entity",
                List.of(new ProgramValue<>(FACTOR, new ProgramFactor.Entity(player.getUUID())))));
        @SuppressWarnings("unchecked")
        var normalQuery = (ProgramNodeExecutor<CommonProgramNodeCatalog.BlockNormalConfiguration>)
                Objects.requireNonNull(executor.find(
                        Objects.requireNonNull(ProgramFactorCatalog.variant(CommonProgramNodeIds.BLOCK_NORMAL))));
        var configuration = new CommonProgramNodeCatalog.BlockNormalConfiguration(CommonProgramNodeCatalog.BlockNormalMode.VIEW);
        var normal = normalQuery.execute(context, configuration, inputs).outputs().get("normal");
        check(normal != null && normal.type().equals(VECTOR) && normal.value().equals(new ProgramVector(-1, 0, 0)),
                "Expected west block face, got " + normal);
        player.setYRot(-45);
        player.setXRot(-30);
        player.setYHeadRot(-45);
        @SuppressWarnings("unchecked")
        var lookDirection = (ProgramNodeExecutor<Object>)
                Objects.requireNonNull(executor.find(
                        Objects.requireNonNull(ProgramFactorCatalog.variant(CommonProgramNodeIds.ENTITY_LOOK_DIRECTION))));
        var direction = lookDirection.execute(context, null, inputs).outputs().get("direction");
        check(direction != null && direction.type().equals(VECTOR)
                        && direction.value() instanceof ProgramVector value
                        && Math.abs(value.length() - 1) <= 1.0E-12 && value.x() > 0 && value.y() > 0 && value.z() > 0,
                "Expected a diagonal unit look vector, got " + direction);
    }

    @SuppressWarnings("unchecked")
    private static ProgramNodeExecutor<String> executor(String path) {
        return (ProgramNodeExecutor<String>) CommonProgramExecutors.INSTANCE.find(AcademyCraft.academy("program/core/query/" + path));
    }

    private static Object query(ProgramNodeExecutor<String> executor, ProgramVmContext context, String kind, ProgramInputView inputs) {
        return executor.execute(context, kind, inputs).outputs().get("value").value();
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
