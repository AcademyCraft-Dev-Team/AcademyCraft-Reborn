package org.academy.internal.server.time.gametest;

import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.api.common.gametest.GameTestData;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Rotation;
import org.academy.AcademyCraft;
import org.academy.api.server.time.*;

import java.util.ArrayList;

@GameTestHolder("academy")
public final class TemporalReplayCapacityGameTests {
    private static final ResourceLocation TYPE = AcademyCraft.academy("temporal_replay_capacity");

    private TemporalReplayCapacityGameTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalReplayCapacityGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(TYPE);
        event.registerTest(AcademyCraft.academy("time_replay_capacity"), new Instance(GameTestData.of(
                environment, ResourceLocation.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var markers = new ArrayList<Entity>();
        var first = helper.spawn(EntityType.MARKER, 2, 2, 2);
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
                        markers.add(helper.spawn(EntityType.MARKER, 2, 2, 2));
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

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
    }
}
