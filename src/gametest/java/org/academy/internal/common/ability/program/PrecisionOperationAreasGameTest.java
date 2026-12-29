package org.academy.internal.common.ability.program;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.program.ProgramDirection;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.common.ability.program.ProgramValue;
import org.academy.api.common.ability.program.ProgramValueTypes;
import org.academy.api.common.ability.program.ProgramVector;
import org.academy.api.common.ability.program.ProgramWorldPosition;
import org.academy.api.common.attribute.PlayerAttributes;
import org.academy.api.common.data.AbilityData;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.ability.program.PrecisionOperationAreas;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramNodeCatalog;
import org.academy.internal.common.ability.accelerator.program.AcceleratorProgramStrength;
import org.academy.internal.common.ability.accelerator.program.ServerAcceleratorProgramRuntime;
import org.academy.internal.common.ability.program.registry.AbilityProgramDefinitions;
import org.jspecify.annotations.NonNull;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;
import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class PrecisionOperationAreasGameTest {
    private static final Identifier ID = AcademyCraft.academy("precision_operation_areas");
    private static final Map<UUID, BlockPos> BINDINGS = new HashMap<>();

    private PrecisionOperationAreasGameTest() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, ID, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTest(RegisterGameTestsEvent event) {
        PrecisionOperationAreas.register(ID, (player, category, use, output) -> {
            var position = BINDINGS.get(player.getUUID());
            if (!AcceleratorProgramNodeCatalog.ACCELERATOR.equals(category)
                    || position == null || !hasChunkAt(player.level(), position)) return;
            var block = player.level().getBlockEntity(position);
            if (block != null) PrecisionOperationAreas.atBlock(player, block, 8).ifPresent(output);
        });
        var environment = event.registerEnvironment(ID, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(ID, new Instance(new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper, ServerPlayer player) throws Exception {
        var level = player.level();
        var ability = AbilitySystemServer.getSystem(player);
        verifyRegisteredQueries(helper, player);
        ability.setPlayerAbilityCategory(player.getUUID(), AbilityCategories.ACCELERATOR.get());
        ability.setPlayerLevel(player.getUUID(), 5);
        ability.setPlayerBaseMaxCP(player.getUUID(), 10000);
        ability.setPlayerAvailableCP(player.getUUID(), 10000);
        ability.setPlayerStatus(player.getUUID(), AbilityData.Status.NORMAL);
        var skill = Skills.VECTOR_ACCEL.get();
        ability.addPlayerSkill(player, skill.getKeyString());
        if (!skill.isEnabled(player)) ability.toggleSkill(player.getUUID(), skill.getKeyString());

        var attribute = player.getAttribute(PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        if (attribute == null) throw helper.assertionException(Component.literal("Player range attribute is missing"));
        var category = AcceleratorProgramNodeCatalog.ACCELERATOR;
        var query = new ServerProgramTargetResolver(player, category, 32);
        var point = player.position().add(30, 0, 0);
        var position = new ProgramWorldPosition(level.dimension().identifier(), point.x, point.y, point.z);
        rejects(() -> query.requireLocalPosition(position));
        attribute.setBaseValue(1.5);
        helper.assertTrue(query.requireLocalPosition(position).equals(point), Component.literal("Range did not increase"));
        attribute.setBaseValue(0.5);
        helper.assertTrue(ProgramReach.action(player, category).playerRadius() == 12,
                Component.literal("Action radius did not decrease"));
        rejects(() -> query.requireLocalPosition(position));

        var anchor = helper.absolutePos(new BlockPos(4, 5, 4));
        var targetPosition = Vec3.atCenterOf(anchor.east(2));
        var previous = level.getBlockState(anchor);
        var target = new ArmorStand(level, targetPosition.x, targetPosition.y, targetPosition.z);
        try {
            level.setBlock(anchor, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
            helper.assertTrue(level.addFreshEntity(target), Component.literal("Remote target did not spawn"));
            var action = new ServerAcceleratorProgramRuntime(player)
                    .applyVector(target, new ProgramDirection(1, 0, 0), AcceleratorProgramStrength.CONTROLLED);
            rejects(action::validate);
            BINDINGS.put(player.getUUID(), anchor);
            var bound = new ProgramSpaceGameTest.Run(player, category, query);
            var nearby = bound.execute(AcademyCraft.academy("program/core/query/factor_nearby"),
                    new ProgramFactorSpatialNodes.BoxConfiguration("entity", false),
                    Map.of("position", List.of(vector(Vec3.atCenterOf(anchor)))));
            checkTarget(nearby, target, true, "bound area");
            var ray = AcademyCraft.academy("program/core/query/factor_raycast");
            var start = vector(targetPosition.add(-44, 1, 0));
            for (int i = 0; i <= 44; i += 8) level.getChunkAt(anchor.west(i));
            var east = vector(new Vec3(1, 0, 0));
            checkTarget(bound.execute(ray, "entity", Map.of("position", List.of(start), "direction", List.of(east))),
                    target, true, "bound ray");
            checkTarget(bound.execute(ray, "entity", Map.of("position", List.of(start), "direction", List.of(east),
                    "radius", List.of(new ProgramValue<>(ProgramValueTypes.FLOAT, 5.0)))), target, false, "short bound ray");
            helper.assertTrue(query.positionOf(target).isPresent(), Component.literal("The bound block did not grant query access"));
            var center = new ProgramWorldPosition(level.dimension().identifier(), target.getX(), target.getY(), target.getZ());
            helper.assertTrue(query.entitiesAround(center, 2).contains(target), Component.literal("Remote target was not acquired"));
            var corner = new ProgramVector(targetPosition.x, targetPosition.y, targetPosition.z);
            helper.assertTrue(ProgramFactorBoxQuery.run(player, "entity", false, corner, corner).size() == 1,
                    Component.literal("Remote target was not included in box query"));
            action.validate();
            action.apply();
            helper.assertTrue(target.getDeltaMovement().x > 0, Component.literal("Remote action did not settle"));

            level.setBlock(anchor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            helper.assertTrue(query.positionOf(target).isEmpty(), Component.literal("Removed anchor still granted query access"));
            rejects(action::validate);
        } finally {
            BINDINGS.remove(player.getUUID());
            target.discard();
            level.setBlock(anchor, previous, Block.UPDATE_CLIENTS);
        }
    }

    private static ProgramValue<ProgramVector> vector(Vec3 point) {
        return new ProgramValue<>(ProgramValueTypes.VECTOR, new ProgramVector(point.x, point.y, point.z));
    }

    private static void checkTarget(Map<String, ProgramValue<?>> outputs, ArmorStand target, boolean expected, String label) {
        var value = outputs.get("value").value();
        var ref = new ProgramFactor.Entity(target.getUUID());
        boolean found = value instanceof ProgramFactor.Collection(var members) ? members.contains(ref) : value.equals(ref);
        if (found != expected) throw new AssertionError(label + " expected=" + expected + " got " + value);
    }

    private static void verifyRegisteredQueries(GameTestHelper helper, ServerPlayer player) {
        var level = player.level();
        var original = player.position();
        var attribute = requireAttribute(player, PlayerAttributes.PRECISION_OPERATION_RANGE_MULTIPLIER);
        var entityQuery = new ProgramFactorSpatialNodes.BoxConfiguration("entity", false);
        var pos = Vec3.atCenterOf(helper.absolutePos(new BlockPos(4, 10, 4)));
        var target = new ArmorStand(level, pos.x, pos.y, pos.z);
        helper.assertTrue(level.addFreshEntity(target), Component.literal("Range fixture failed to spawn"));
        try {
            for (var type : List.of(AbilityCategories.ACCELERATOR.get(), AbilityCategories.TELEPORT.get(),
                    AbilityCategories.ELECTROMASTER.get(), AbilityCategories.MELTDOWNER.get(), AbilityCategories.MENTALOUT.get(),
                    AbilityCategories.AEROMANIP.get(), AbilityCategories.DARKMATTER.get())) {
                AbilitySystemServer.getSystem(player).setPlayerAbilityCategory(player.getUUID(), type);
                var category = type.getKey();
                var limits = AbilityProgramDefinitions.require(category).spatialLimits();
                var run = new ProgramSpaceGameTest.Run(player, category, new ServerProgramTargetResolver(player, category, 128));
                var base = limits.queryRange();
                for (int multiplier : new int[]{1, 2, 4}) {
                    attribute.setBaseValue(multiplier);
                    if (ProgramReach.action(player, category).playerRadius() != multiplier * limits.actionRange())
                        throw new AssertionError("Action range " + category);
                    for (double distance : new double[]{base, base + 3, base * multiplier, base * multiplier + 3}) {
                        boolean expected = distance <= base * multiplier;
                        var label = category + " x" + multiplier + " d=" + distance;
                        var origin = pos.add(0, 0, -distance);
                        player.snapTo(origin.x, origin.y, origin.z, 0, 0);
                        for (int i = 0; i < distance; i += 16) level.getChunkAt(BlockPos.containing(origin.add(0, 0, i)));
                        var look = AcademyCraft.academy("program/core/query/factor_look_target");
                        var near = AcademyCraft.academy("program/core/query/factor_nearby");
                        checkTarget(run.execute(look, "entity", Map.of()), target, expected, label + " sight");
                        checkTarget(run.execute(near, entityQuery, Map.of("position", List.of(vector(origin)))),
                                target, expected, label + " nearby");
                        checkTarget(run.execute(near, entityQuery, Map.of("position", List.of(vector(origin)),
                                "radius", List.of(new ProgramValue<>(ProgramValueTypes.FLOAT, 2.0)))), target, false, label + " small");
                        checkTarget(run.execute(AcademyCraft.academy("program/core/query/factor_raycast"), "entity",
                                Map.of("position", List.of(vector(origin.add(0, 1, 0))),
                                        "direction", List.of(vector(new Vec3(0, 0, 1))))), target, expected, label + " ray");
                        if (expected) checkTarget(run.execute(AcademyCraft.academy("program/core/query/factor_box_targets"),
                                entityQuery, Map.of("from", List.of(vector(pos)), "to", List.of(vector(pos)))), target, true, label + " box");
                    }
                }
                AcademyCraft.LOGGER.info("RANGE PASS {} base={} x1/x2/x4", category, base);
            }
        } finally {
            attribute.setBaseValue(1);
            player.snapTo(original.x, original.y, original.z, 0, 0);
            target.discard();
        }
    }

    private static void rejects(CheckedCheck check) throws Exception {
        try {
            check.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Out-of-range operation was accepted");
    }

    @FunctionalInterface
    private interface CheckedCheck {
        void run() throws Exception;
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override public void run(@NonNull GameTestHelper helper) {
            try (var peer = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "range-peer",
                    helper.absoluteVec(new Vec3(-37.5, 5, 4.5)))) {
                verify(helper, peer.player());
            } catch (Exception failure) {
                AcademyCraft.LOGGER.error("Precision operation area validation failed", failure);
                throw new IllegalStateException(failure.getMessage(), failure);
            }
            helper.succeed();
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }

        @Override protected @NonNull MutableComponent typeDescription() {
            return Component.literal("Precision operation range attributes and bound-block targeting");
        }
    }
}
