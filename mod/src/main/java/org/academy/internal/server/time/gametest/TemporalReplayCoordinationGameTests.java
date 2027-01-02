package org.academy.internal.server.time.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@EventBusSubscriber
public final class TemporalReplayCoordinationGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_replay_coordination_function");
    private static final Set<TemporalChannel> CHANNELS = Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER);
    private static final TemporalPauseSource SOURCE = TemporalPauseSource.ACADEMY_PAUSE;

    private TemporalReplayCoordinationGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/replay_coordination"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_replay_coordination"), new Instance(data));
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final TemporalService service;
        private final List<AutoCloseable> leases = new ArrayList<>();
        private final Mob target, resident, hardImmune, rateImmune;
        private final Vec3 start, center, entry, end;
        private final TemporalScope single;
        private final TemporalScope.Sphere sphere;
        private @Nullable TemporalTimeline actor, area;
        private int entryTick;

        Scenario(GameTestHelper helper) {
            this.helper = helper;
            service = TemporalApi.get(helper.getLevel().getServer());
            target = spawn(1, 1);
            resident = spawn(4, 3);
            hardImmune = spawn(4, 1);
            rateImmune = spawn(4, 5);
            start = target.position();
            center = resident.position();
            entry = center.add(-1.5, 0, -1);
            end = center.add(-1.5, 0, 1);
            single = TemporalScope.entities(Set.of(target.getUUID()));
            sphere = TemporalScope.sphere(helper.getLevel().dimension(), center, 2.25);
        }

        private Mob spawn(int x, int z) {
            var mob = helper.spawn(EntityTypes.HUSK, x, 3, z);
            mob.setNoAi(true);
            mob.setNoGravity(true);
            mob.setHealth(18);
            return mob;
        }

        void run() {
            helper.runAtTickTime(39, this::cleanup);
            checked(this::start).run();
            helper.startSequence()
                    .thenExecuteAfter(1, checked(() -> {
                        target.setPos(entry);
                        target.setHealth(14);
                    }))
                    .thenExecuteAfter(1, checked(() -> {
                        entryTick = Objects.requireNonNull(actor).availableTicks();
                        target.setPos(end);
                        target.setHealth(5);
                        resident.setPos(center.add(1, 0, 0));
                        resident.setHealth(4);
                        hardImmune.setHealth(6);
                        rateImmune.setHealth(8);
                    }))
                    .thenExecuteAfter(1, checked(() -> helper.assertTrue(Objects.requireNonNull(area).rewind(1, 1) == 1, "Missing area history")))
                    .thenExecuteAfter(1, checked(this::verifyArea))
                    .thenExecuteAfter(1, checked(this::verifyActor))
                    .thenExecuteAfter(2, checked(this::finish))
                    .thenSucceed();
        }

        private void start() {
            var dimension = TemporalScope.dimension(sphere.dimension());
            try (var _ = service.record(dimension, 2)) {
                reject(single, "single in dimension");
                reject(sphere, "sphere in dimension");
            }
            leases.add(service.acquireField(TemporalField.scale(single, CHANNELS, 0.5)));
            var accelerated = TemporalScope.entities(Set.of(resident.getUUID(), hardImmune.getUUID(), rateImmune.getUUID()));
            leases.add(service.acquireField(TemporalField.scale(accelerated, CHANNELS, 2)));
            leases.add(service.acquireImmunity(hardImmune, SOURCE));
            leases.add(service.acquireTimeControlImmunity(rateImmune));
            actor = service.record(single, 16, TemporalTimeline.Profile.WORLD);
            leases.add(actor);
            reject(single, "duplicate target");
            reject(TemporalScope.sphere(sphere.dimension(), start, 1), "sphere over existing target");
            area = service.record(sphere, 16, TemporalTimeline.Profile.WORLD);
            leases.add(area);
            reject(TemporalScope.entities(Set.of(resident.getUUID())), "target inside existing sphere");
            reject(TemporalScope.sphere(sphere.dimension(), center.add(2, 0, 0), 1), "intersecting spheres");
            reject(TemporalScope.sphere(sphere.dimension(), center.add(3.25, 0, 0), 1), "tangent spheres");
            reject(dimension, "dimension over smaller scopes");
            verifyCapacity();
        }

        private void verifyCapacity() {
            var extra = new ArrayList<TemporalTimeline>();
            try {
                for (int i = 2; i < TemporalTimeline.MAX_TIMELINES_PER_DIMENSION; i++) {
                    extra.add(service.record(TemporalScope.sphere(sphere.dimension(), center.add(0, i + 1, 0), 0.25), 2));
                }
                var another = TemporalScope.sphere(sphere.dimension(), center.add(0, -3, 0), 0.25);
                reject(another, "over-budget recording");
                extra.removeLast().close();
                extra.add(service.record(another, 2));
            } finally {
                for (var timeline : extra) timeline.close();
            }
        }

        private void reject(TemporalScope scope, String reason) {
            TemporalTimeline unexpected;
            try {
                unexpected = service.record(scope, 2);
            } catch (IllegalStateException expected) {
                return;
            }
            unexpected.close();
            helper.assertTrue(false, "Accepted " + reason);
        }

        private void verifyArea() {
            var region = Objects.requireNonNull(area);
            var singleActor = Objects.requireNonNull(actor);
            helper.assertTrue(region.mode() == TemporalTimeline.Mode.PAUSED && singleActor.mode() == TemporalTimeline.Mode.RECORDING,
                    "Region and actor cursors were coupled");
            helper.assertTrue(resident.position().distanceToSqr(center) < 1e-8 && resident.getHealth() == 18,
                    "Area did not restore its own actor");
            helper.assertTrue(target.position().distanceToSqr(end) < 1e-8 && target.getHealth() == 5,
                    "Area rewrote the independently recorded actor");
            verifyRates(0, 0);
            int count = singleActor.availableTicks() - entryTick;
            helper.assertTrue(count > 0 && singleActor.rewind(count, 4) == count, "Missing crossing history");
        }

        private void verifyActor() {
            helper.assertTrue(target.position().distanceToSqr(entry) < 1e-8 && target.getHealth() == 14,
                    "Single actor did not rewind through the paused region");
            var singleActor = Objects.requireNonNull(actor);
            singleActor.resume();
            verifyRates(0, 0);
            singleActor.pause();
            var other = TemporalField.pause(TemporalScope.entities(Set.of(resident.getUUID())), CHANNELS,
                    TemporalPauseSource.EXTERNAL_COMPATIBILITY);
            try (var _ = service.acquireField(other)) {
                Objects.requireNonNull(area).close();
                verifyRates(0, 0);
            }
            verifyRates(0, 2);
            helper.assertTrue(singleActor.rewind(16, 4) > 0, "Area release removed single-actor history");
        }

        private void finish() {
            helper.assertTrue(target.position().distanceToSqr(start) < 1e-8 && target.getHealth() == 18,
                    "Single actor did not return to its original state");
            Objects.requireNonNull(actor).close();
            verifyRates(0.5, 2);
            cleanup();
            AcademyCraft.LOGGER.info("TEMPORAL_REPLAY_COORDINATION_GAME_TEST_PASSED");
        }

        private void verifyRates(double targetRate, double residentRate) {
            helper.assertTrue(service.isImmune(hardImmune, SOURCE) && !service.isRateImmune(hardImmune, SOURCE)
                            && service.isRateImmune(rateImmune, SOURCE) && hardImmune.getHealth() == 6 && rateImmune.getHealth() == 8,
                    "Rewind changed an immune actor or its immunity");
            for (var channel : CHANNELS) {
                helper.assertTrue(service.effectiveScale(target, channel) == targetRate
                                && service.effectiveScale(resident, channel) == residentRate
                                && service.effectiveScale(hardImmune, channel) == 2
                                && service.effectiveScale(rateImmune, channel) == 1,
                        "Lost rate or pause contribution for " + channel);
            }
        }

        private Runnable checked(Runnable action) {
            return () -> {
                try {
                    action.run();
                } catch (RuntimeException | Error failure) {
                    cleanup();
                    throw failure;
                }
            };
        }

        private void cleanup() {
            for (var lease : leases.reversed()) {
                try {
                    lease.close();
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
            }
            leases.clear();
            for (var mob : List.of(target, resident, hardImmune, rateImmune)) mob.discard();
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            new Scenario(helper).run();
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Temporal replay coordination");
        }
    }
}
