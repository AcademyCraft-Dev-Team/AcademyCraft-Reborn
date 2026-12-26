package org.academy.internal.common.ability.program;

import com.google.gson.JsonObject;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.electromaster.MagneticTargets;
import org.academy.api.common.ability.program.ProgramBlockPosition;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramGraph;
import org.academy.api.common.ability.program.ProgramStructureOperationResult;
import org.academy.api.common.data.AbilityData;
import org.academy.api.common.structure.StructureDynamics;
import org.academy.api.common.structure.StructureRef;
import org.academy.api.common.structure.StructureTransactions;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.electromaster.MagneticImbuement;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramExecutionBridge;
import org.academy.internal.common.ability.electromaster.program.ElectromasterProgramNodeIds;
import org.academy.internal.common.ability.electromaster.program.ServerElectromasterProgramRuntime;
import org.academy.internal.common.ability.electromaster.skills.lv3.MagnetManipulation;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.academy.internal.common.ability.program.registry.BaseAbilityProgramDefinition;
import org.academy.internal.common.ability.program.registry.CommonProgramNodeIds;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

public final class PrecisionMagnetismSmoke {
    private PrecisionMagnetismSmoke() {}

    public static BooleanSupplier start(ServerPlayer player) throws Exception {
        var system = AbilitySystemServer.getSystem(player);
        var uuid = player.getUUID();
        system.setPlayerAbilityCategory(uuid, AbilityCategories.ELECTROMASTER.get());
        system.setPlayerLevel(uuid, 5);
        system.setPlayerStatus(uuid, AbilityData.Status.NORMAL);
        system.setPlayerBaseMaxCP(uuid, 10_000);
        system.setPlayerAvailableCP(uuid, 10_000);
        for (var skill : java.util.List.of(Skills.MAGNET_MANIPULATION.get(), Skills.IRON_SAND_ARSENAL.get())) {
            system.addPlayerSkill(player, skill.getKeyString());
            if (!skill.isEnabled(player)) system.toggleSkill(uuid, skill.getKeyString());
        }
        var resources = system.getIronSandResourceService();
        resources.reconcileCapacity(player);
        var sand = resources.account(player);
        var level = player.level();
        var item = new ItemEntity(level, player.getX(), player.getEyeY() + 2, player.getZ(),
                new ItemStack(Items.APPLE));
        item.setDeltaMovement(Vec3.ZERO);
        check(level.addFreshEntity(item), "Could not spawn non-magnetic target");
        try {
            var runtime = new ServerElectromasterProgramRuntime(player);
            var direction = new ProgramDirection(1, 0, 0);
            var before = sand.current();
            check(!MagneticTargets.isMagnetic(item), "Apple was already magnetic");
            runtime.pushVelocity(item, direction, 20, true).apply();
            check(MagneticTargets.isMagnetic(item) && item.getDeltaMovement().x > 0,
                    "Forced magnetic push did not move or magnetize the apple");
            check(Math.abs(sand.current() - (before - MagneticImbuement.IRON_SAND_COST)) < 0.01,
                    "Forced magnetic push did not debit the iron sand ledger");
            before = sand.current();
            runtime.pushVelocity(item, direction, -20, false).apply();
            check(sand.current() == before, "Already magnetized apple required another payment");
        } finally {
            item.discard();
        }

        var seed = player.blockPosition().offset(4, 4, 0);
        var previous = level.getBlockState(seed);
        var center = Vec3.atCenterOf(seed);
        level.setBlockAndUpdate(seed, Blocks.IRON_BLOCK.defaultBlockState());
        aimAt(player, center);
        check(MagnetManipulation.Server.startTargetPull(player), "Skill refused to start pulling");
        return () -> {
            var diagnostic = MagnetManipulation.Server.diagnostic(player).orElse(null);
            if (diagnostic == null) {
                level.setBlockAndUpdate(seed, previous);
                throw new IllegalStateException("Skill lost the placed iron block before capture");
            }
            if (!diagnostic.controlActive()) {
                MagnetManipulation.Server.startTargetPull(player);
                return false;
            }
            var motion = StructureDynamics.motion(level, Objects.requireNonNull(diagnostic.reference())).orElse(null);
            if (motion == null || motion.pose().localToWorldPoint(motion.localCenterOfMass()).distanceTo(center) < 0.2) {
                MagnetManipulation.Server.startTargetPull(player);
                return false;
            }
            try {
                check(level.getBlockState(seed).isAir() && diagnostic.blockCount() == 1,
                        "Skill did not physicalize exactly the placed iron block");
                return true;
            } finally {
                MagnetManipulation.Server.stopTargetPull(player);
                StructureTransactions.discard(level.getServer(), diagnostic.reference());
                level.setBlockAndUpdate(seed, previous);
            }
        };
    }

    public static BooleanSupplier startStructureHandoff(ServerPlayer player) {
        var level = player.level();
        var seed = player.blockPosition().offset(4, 5, 0);
        var previous = level.getBlockState(seed);
        var host = new ProgramBlockPosition(level.dimension().identifier(), seed.getX(), seed.getY(), seed.getZ());
        var runtime = new ServerElectromasterProgramRuntime(player);
        var sand = AbilitySystemServer.getSystem(player).getIronSandResourceService().account(player);
        level.setBlockAndUpdate(seed, Blocks.STONE.defaultBlockState());
        var rejected = runtime.extractStructure(host, 1, false);
        check(rejected.result().status() == ProgramStructureOperationResult.Status.REJECTED,
                "Unmagnetized stone was admitted to normal extraction");
        var before = sand.current();
        var started = runtime.extractStructure(host, 1, true);
        check(started.result().status() == ProgramStructureOperationResult.Status.PENDING
                        && Math.abs(sand.current() - (before - MagneticImbuement.IRON_SAND_COST)) < 0.01,
                "Forced structure extraction did not reserve iron sand: " + started.result());
        return new BooleanSupplier() {
            private StructureRef captured;

            @Override
            public boolean getAsBoolean() {
                if (captured == null) {
                    var operation = runtime.extractStructure(host, 1, true);
                    if (operation.result().status() == ProgramStructureOperationResult.Status.PENDING) return false;
                    check(operation.result().status() == ProgramStructureOperationResult.Status.COMPLETED
                                    && operation.structure() != null,
                            "Forced structure extraction failed: " + operation.result());
                    captured = operation.structure().reference();
                    check(level.getBlockState(seed).isAir() && MagneticImbuement.active(level, captured),
                            "Captured stone was not magnetized");
                    var reactivated = new StructureRef(captured.id(), captured.dimension(), captured.backend(),
                            captured.generation() + 1);
                    check(MagneticImbuement.active(level, reactivated), "Paid magnetism was tied to an activation");
                    var motion = StructureDynamics.motion(level, captured).orElseThrow();
                    aimAt(player, motion.pose().localToWorldPoint(motion.localCenterOfMass()));
                    check(MagnetManipulation.Server.startTargetPull(player), "Normal magnetic pull could not start");
                    return false;
                }
                var diagnostic = MagnetManipulation.Server.diagnostic(player).orElse(null);
                check(diagnostic != null, "Normal magnetic pull failed to adopt the forced structure");
                if (!diagnostic.controlActive()) {
                    MagnetManipulation.Server.startTargetPull(player);
                    return false;
                }
                try {
                    check(captured.equals(diagnostic.reference()), "Normal magnetic pull adopted the wrong body");
                    return true;
                } finally {
                    MagnetManipulation.Server.stopTargetPull(player);
                    StructureTransactions.discard(level.getServer(), captured);
                    level.setBlockAndUpdate(seed, previous);
                }
            }
        };
    }

    public static BooleanSupplier startProgramGraph(ServerPlayer player) {
        var level = player.level();
        var seed = player.blockPosition().offset(5, 5, 0);
        var previous = level.getBlockState(seed);
        level.setBlockAndUpdate(seed, Blocks.STONE.defaultBlockState());
        aimAt(player, Vec3.atCenterOf(seed));
        var category = AcademyCraft.academy("electromaster");
        var extract = ElectromasterProgramNodeIds.STRUCTURE_EXTRACT;
        var lookConfig = new JsonObject();
        lookConfig.addProperty("kind", "block");
        var captureConfig = new JsonObject();
        captureConfig.addProperty("budget", 1);
        captureConfig.addProperty("force_magnetize", true);
        var velocity = new JsonObject();
        velocity.addProperty("y", 3);
        var graph = new ProgramGraph(List.of(
                new ProgramGraph.Node(1, BaseAbilityProgramDefinition.entryId(category), 1, new JsonObject()),
                new ProgramGraph.Node(2, AcademyCraft.academy("program/core/query/factor_look_target"), 1, lookConfig),
                new ProgramGraph.Node(3, extract, 1, captureConfig),
                new ProgramGraph.Node(4, CommonProgramNodeIds.VECTOR_CONSTRUCT, 1, velocity),
                new ProgramGraph.Node(5, AcademyCraft.academy("program/core/action/electromaster_center_motion"), 1, new JsonObject())),
                List.of(edge(1, "flow", 3, "flow"), edge(2, "value", 3, "host"),
                        edge(3, "flow", 5, "flow"), edge(3, "structure", 5, "structure"),
                        edge(4, "vector", 5, "velocity")));
        var compiled = AbilityProgramDefinitions.require(category).compile(graph, Set.of(Skills.MAGNET_MANIPULATION.get().getKey()));
        check(compiled.valid(), "Magnetic control graph did not compile: " + compiled.diagnostics());
        var invocation = new ProgramInvocationContext(UUID.randomUUID(), 0, null, null, 0, null, null, null);
        var completion = new AtomicReference<ProgramVmResult>();
        invocation.onRunComplete(completion::set);
        check(ElectromasterProgramExecutionBridge.executeServer(compiled.program(), player, 1, invocation).successful(),
                "Magnetic control graph did not start");
        return () -> {
            var result = completion.get();
            if (result == null) return false;
            check(result.status() == ProgramVmResult.Status.COMPLETED && level.getBlockState(seed).isAir(),
                    "Magnetic control graph failed after removing the source: " + result);
            level.setBlockAndUpdate(seed, previous);
            return true;
        };
    }

    public static void verifyTransfer(ServerPlayer player) throws Exception {
        var level = player.level();
        var target = player.blockPosition().offset(3, 4, 0);
        var previous = level.getBlockState(target);
        var runtime = new ServerElectromasterProgramRuntime(player);
        var address = new ProgramBlockPosition(level.dimension().identifier(), target.getX(), target.getY(), target.getZ());
        var inventory = player.getInventory();
        var previousItem = inventory.getItem(8).copy();
        var sand = AbilitySystemServer.getSystem(player).getIronSandResourceService().account(player);
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        try {
            inventory.setItem(8, new ItemStack(Items.IRON_BLOCK));
            runtime.magneticTransfer(address, 9, false, false).apply();
            check(inventory.getItem(8).isEmpty() && level.getBlockState(target).is(Blocks.IRON_BLOCK),
                    "Magnetic transfer did not place the iron block from slot nine");
            runtime.magneticTransfer(address, 9, true, false).apply();
            check(inventory.getItem(8).is(Items.IRON_BLOCK) && level.getBlockState(target).isAir(),
                    "Magnetic transfer did not recover the iron block to slot nine");
            inventory.setItem(8, new ItemStack(Items.APPLE));
            double before = sand.current();
            runtime.magneticTransfer(address, 9, false, true).apply();
            check(inventory.getItem(8).isEmpty()
                            && Math.abs(sand.current() - (before - MagneticImbuement.IRON_SAND_COST)) < 0.01,
                    "Forced item transfer did not charge iron sand");
            before = sand.current();
            runtime.magneticTransfer(address, 9, true, false).apply();
            check(inventory.getItem(8).is(Items.APPLE) && sand.current() == before,
                    "Magnetic transfer did not recover the freshly magnetized item");
        } finally {
            inventory.setItem(8, previousItem);
            level.setBlockAndUpdate(target, previous);
        }
    }

    private static ProgramGraph.Edge edge(int source, String output, int target, String input) {
        return new ProgramGraph.Edge(new ProgramGraph.Endpoint(source, output), new ProgramGraph.Endpoint(target, input));
    }

    private static void aimAt(ServerPlayer player, Vec3 target) {
        var aim = target.subtract(player.getEyePosition());
        player.setYRot((float) Math.toDegrees(Math.atan2(-aim.x, aim.z)));
        player.setXRot((float) -Math.toDegrees(Math.atan2(aim.y, aim.horizontalDistance())));
    }

    private static void check(boolean valid, String detail) {
        if (!valid) throw new IllegalStateException(detail);
    }
}
