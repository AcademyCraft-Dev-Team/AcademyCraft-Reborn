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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;
import org.academy.internal.server.time.TemporalRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@EventBusSubscriber
public final class TemporalReplayGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_replay_function");
    private static final Set<TemporalChannel> CHANNELS = Set.of(TemporalChannel.ENTITY, TemporalChannel.ACADEMY_SCHEDULER);

    private TemporalReplayGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/replay"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                50, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_replay"), new Instance(data));
    }

    private static Mob actor(GameTestHelper helper, int x, int z) {
        var actor = helper.spawn(EntityTypes.HUSK, x, 3, z);
        actor.setNoAi(true);
        actor.setNoGravity(true);
        return actor;
    }

    private static void verify(GameTestHelper helper) {
        var target = actor(helper, 1, 1);
        var immune = actor(helper, 1, 3);
        var crossing = actor(helper, 1, 5);
        var outside = actor(helper, 5, 1);
        var service = (TemporalRuntime) TemporalApi.get(target);
        var start = target.position();
        var second = immune.position();
        var third = crossing.position();
        var fourth = outside.position();
        var single = TemporalScope.entities(Set.of(target.getUUID()));
        var sphere = TemporalScope.sphere(helper.getLevel().dimension(), start.add(1, 0, 2), 2.75);
        var leases = new ArrayList<AutoCloseable>();
        Runnable cleanup = () -> {
            for (var lease : leases.reversed()) {
                try {
                    lease.close();
                } catch (Exception error) {
                    throw new IllegalStateException(error);
                }
            }
            for (var actor : List.of(target, immune, crossing, outside)) actor.discard();
        };
        helper.runAtTickTime(49, cleanup);
        var slowdown = service.acquireField(TemporalField.scale(single, CHANNELS, 0.5));
        leases.add(slowdown);
        var recording = service.record(single, 16);
        leases.add(recording);
        int[] schedulerTicks = {0};
        Runnable dispatch = () -> service.dispatchAcademySchedulerTicks(target.getUUID(), recording.id(),
                () -> schedulerTicks[0]++);
        dispatch.run();
        helper.assertValueEqual(schedulerTicks[0], 0, "Slowdown unexpectedly ran a whole scheduler tick");
        var regional = new TemporalTimeline[1];
        var ticks = new int[2];
        helper.startSequence()
                .thenExecuteAfter(1, () -> target.setPos(start.add(1, 0, 0)))
                .thenExecuteAfter(1, () -> target.setPos(start.add(2, 0, 0)))
                .thenExecuteAfter(1, () -> {
                    helper.assertTrue(recording.rewind(16, 0.5) >= 2, "Missing real-time recording intervals");
                    helper.assertTrue(service.effectiveScale(target, TemporalChannel.ENTITY) == 0
                            && service.effectiveScale(target, TemporalChannel.ACADEMY_SCHEDULER) == 0
                            && service.effectiveScale(immune, TemporalChannel.ENTITY) == 1, "Bad single-entity hold");
                })
                .thenExecuteAfter(1, () -> {
                    helper.assertTrue(Math.abs(target.getX() - start.x - 1.5) < 1e-5, "Missing sub-tick motion");
                    dispatch.run();
                    helper.assertValueEqual(schedulerTicks[0], 0, "Rewind advanced the scheduler");
                    recording.pause();
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(Math.abs(target.getX() - start.x - 1.5) < 1e-5, "Pause did not hold");
                    recording.rewind(16, 4);
                })
                .thenExecuteAfter(2, () -> {
                    helper.assertTrue(recording.mode() == TemporalTimeline.Mode.PAUSED
                            && target.position().distanceToSqr(start) < 1e-8, "Did not reach the oldest frame");
                    recording.resume();
                    helper.assertTrue(service.effectiveScale(target, TemporalChannel.ENTITY) == 0.5
                            && recording.availableTicks() == 0, "Resume lost slowdown or retained the future");
                    dispatch.run();
                    helper.assertValueEqual(schedulerTicks[0], 1, "Hold dropped the scheduler's fractional credit");
                    recording.close();
                    slowdown.close();
                    leases.add(service.acquireTimeControlImmunity(immune));
                    try (var _ = service.record(TemporalScope.entities(Set.of(immune.getUUID())), 16)) {
                        helper.assertTrue(false, "An immune entity acquired a timeline");
                    } catch (IllegalArgumentException expected) {
                        helper.assertTrue(service.isTimeStopImmune(immune), "Unexpected immunity rejection");
                    }
                    leases.add(service.acquireField(TemporalField.scale(single, CHANNELS, 2)));
                    regional[0] = service.record(sphere, 16);
                    leases.add(regional[0]);
                    crossing.setPos(third.add(4, 0, 0));
                })
                .thenExecuteAfter(1, () -> {
                    target.setPos(start.add(2, 0, 0));
                    immune.setPos(second.add(2, 0, 0));
                    crossing.setPos(third.add(2, 0, 0));
                    outside.setPos(fourth.add(0, 0, 1));
                })
                .thenExecuteAfter(2, () -> {
                    ticks[0] = immune.tickCount;
                    regional[0].rewind(16, 4);
                    helper.assertTrue(service.effectiveScale(outside, TemporalChannel.ENTITY) == 1,
                            "Sphere paused an outside entity");

                    ticks[1] = outside.tickCount;
                    helper.getLevel().tickNonPassenger(outside);
                    helper.assertTrue(outside.tickCount > ticks[1], "Outside entity tick was intercepted");
                })
                .thenExecuteAfter(3, () -> {
                    helper.assertTrue(target.position().distanceToSqr(start) < 1e-8, "Sphere missed in-range target");
                    helper.assertTrue(immune.tickCount > ticks[0] && immune.position().distanceToSqr(second.add(2, 0, 0)) < 1e-8,
                            "Immune actor froze or rewound");
                    helper.assertTrue(outside.position().distanceToSqr(fourth.add(0, 0, 1)) < 1e-8,
                            "Outside entity moved from " + fourth.add(0, 0, 1) + " to " + outside.position());
                    helper.assertTrue(crossing.position().distanceToSqr(third.add(2, 0, 0)) < 1e-8,
                            "Fast seek crossed an unrecorded gap");
                    regional[0].resume();
                    helper.assertTrue(service.effectiveScale(target, TemporalChannel.ENTITY) == 2,
                            "Resume lost the acceleration field");
                })
                .thenExecuteAfter(1, () -> target.setPos(start.add(1, 0, 0)))
                .thenExecuteAfter(2, () -> {
                    regional[0].rewind(16, 0.5);
                    leases.add(service.acquireTimeStopImmunity(target));
                })
                .thenExecuteAfter(7, () -> {
                    try {
                        helper.assertTrue(target.position().distanceToSqr(start.add(1, 0, 0)) < 1e-8
                                && service.effectiveScale(target, TemporalChannel.ENTITY) == 2, "Late immunity ignored");
                        try (var _ = service.acquireField(TemporalField.pause(single, CHANNELS,
                                TemporalPauseSource.ACADEMY_PAUSE))) {
                            leases.getLast().close();
                            regional[0].close();
                            helper.assertTrue(service.effectiveScale(target, TemporalChannel.ENTITY) == 0,
                                    "Closing replay removed an independent pause");
                        } catch (Exception error) {
                            throw new IllegalStateException(error);
                        }
                        helper.assertTrue(service.effectiveScale(target, TemporalChannel.ENTITY) == 2, "Leaked hold");
                        AcademyCraft.LOGGER.info("TEMPORAL_REPLAY_GAME_TEST_PASSED");
                    } finally {
                        cleanup.run();
                    }
                })
                .thenSucceed();
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            verify(helper);
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Entity and sphere time replay");
        }
    }
}
