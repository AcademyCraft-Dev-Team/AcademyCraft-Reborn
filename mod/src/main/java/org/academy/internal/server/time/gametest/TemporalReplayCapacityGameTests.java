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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber
public final class TemporalReplayCapacityGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_replay_capacity");

    private TemporalReplayCapacityGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("time_replay_capacity"), new Instance(GameTestData.of(
                environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var markers = new ArrayList<Entity>();
        var first = helper.spawn(EntityTypes.MARKER, 2, 2, 2);
        markers.add(first);
        var origin = first.position();
        var key = helper.getLevel().dimension();
        var service = TemporalApi.get(first);
        var area = service.record(TemporalScope.sphere(key, origin, 2), 8);
        var recordings = new ArrayList<TemporalTimeline>();
        recordings.add(area);
        Runnable cleanup = () -> {
            for (var recording : recordings) recording.close();
            markers.forEach(Entity::discard);
        };
        helper.runAtTickTime(39, cleanup);
        helper.startSequence()
                .thenExecuteAfter(2, () -> area.rewind(8, 4))
                .thenExecuteAfter(1, () -> {
                    helper.assertTrue(area.mode() == TemporalTimeline.Mode.PAUSED, "Area did not hold");
                    for (int i = 0; i < TemporalTimeline.MAX_REGION_ENTITIES; i++) {
                        markers.add(helper.spawn(EntityTypes.MARKER, 2, 2, 2));
                    }
                    try {
                        area.resume();
                        helper.assertTrue(false, "Oversized area resumed");
                    } catch (IllegalStateException expected) {
                        helper.assertTrue(area.mode() == TemporalTimeline.Mode.CLOSED
                                && service.effectiveScale(first, TemporalChannel.ENTITY) == 1, "Capacity leaked a hold");
                    }
                    recordings.add(service.record(TemporalScope.dimension(key), 8));
                })
                .thenExecuteAfter(3, () -> markers.forEach(marker -> marker.setPos(origin.add(1, 0, 0))))
                .thenExecuteAfter(2, () -> recordings.getLast().rewind(8, 4))
                .thenExecuteAfter(2, () -> {
                    try {
                        helper.assertTrue(recordings.getLast().mode() == TemporalTimeline.Mode.PAUSED
                                        && markers.stream().allMatch(marker -> marker.position().equals(origin)),
                                "Dimension did not restore every loaded actor");
                        AcademyCraft.LOGGER.info("TEMPORAL_REPLAY_CAPACITY_GAME_TEST_PASSED actors={}", markers.size());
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
            return Component.literal("Temporal recording capacity");
        }
    }
}
