package org.academy.internal.server.time.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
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
import org.academy.api.server.time.*;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalReplayAdapterGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_replay_adapters");

    private TemporalReplayAdapterGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("time_replay_adapters"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    // Reuse mutable storage at both API boundaries to exercise defensive copies.
    private static class Channel implements TemporalReplayAdapter {
        final byte[] value = {1};
        final List<Byte> writes = new ArrayList<>();
        int reads;

        @Override public byte @Nullable [] capture(@NonNull Entity entity) {
            reads++;
            return value[0] < 0 ? null : value;
        }

        @Override public boolean restore(@NonNull Entity entity, byte @NonNull [] sample) {
            value[0] = sample[0];
            writes.add(sample[0]);
            sample[0] = 100;
            return true;
        }
    }

    private static void verify(GameTestHelper helper) {
        var target = helper.spawn(EntityTypes.HUSK, 2, 3, 2);
        target.setNoGravity(true);
        target.setNoAi(true);
        var service = TemporalApi.get(target);
        var single = TemporalScope.entities(Set.of(target.getUUID()));
        var normal = new Channel();
        var gap = new Channel();
        var conflict = new Channel();
        var removed = new Channel();
        var replacement = new Channel();
        var registrations = new ArrayList<TemporalReplayAdapter.Registration>();
        Runnable cleanup = () -> {
            for (var registration : registrations) registration.close();
            target.discard();
        };
        helper.runAtTickTime(39, cleanup);
        var id = AcademyCraft.academy("test/rebind");
        var owner = service.registerReplayAdapter(id, EntityTypes.HUSK, removed);
        registrations.add(owner);
        verifyOwnership(helper, owner);
        registrations.add(service.registerReplayAdapter(AcademyCraft.academy("test/value"), EntityTypes.HUSK, normal));
        registrations.add(service.registerReplayAdapter(AcademyCraft.academy("test/gap"), EntityTypes.HUSK, gap));
        registrations.add(service.registerReplayAdapter(AcademyCraft.academy("test/conflict"), EntityTypes.HUSK, conflict));
        try (var motion = service.record(single, 8)) {
            helper.assertTrue(normal.reads == 0, "Motion profile called a world adapter");
        }
        var session = service.record(single, 16, TemporalTimeline.Profile.WORLD);
        helper.runAtTickTime(38, () -> session.close());
        helper.startSequence()
                .thenExecuteAfter(1, () -> normal.value[0] = gap.value[0] = conflict.value[0] = removed.value[0] = 2)
                .thenExecuteAfter(1, () -> gap.value[0] = -1)
                .thenExecuteAfter(1, () -> gap.value[0] = 2)
                .thenExecuteAfter(1, () -> normal.value[0] = gap.value[0] = conflict.value[0] = removed.value[0] = 3)
                .thenExecuteAfter(1, () -> {
                    owner.close();
                    registrations.add(service.registerReplayAdapter(id, EntityTypes.HUSK, replacement));
                    session.pause();
                    conflict.value[0] = 9;
                    session.rewind(16, 4);
                })
                .thenExecuteAfter(3, () -> {
                    try {
                        helper.assertTrue(session.mode() == TemporalTimeline.Mode.PAUSED
                                && normal.writes.equals(List.of((byte) 2, (byte) 1)), "Lost a discrete transition");
                        helper.assertTrue(gap.writes.equals(List.of((byte) 2)), "Crossed a missing snapshot");
                        helper.assertTrue(conflict.writes.isEmpty() && conflict.value[0] == 9,
                                "Overwrote an external change");
                        helper.assertTrue(removed.writes.isEmpty() && replacement.reads == 0 && replacement.writes.isEmpty(),
                                "A re-registration inherited an old recording");
                        helper.assertTrue(session.skippedChanges() >= 2, "Unreported adapter conflicts");
                    } finally {
                        session.close();
                        for (var registration : registrations) registration.close();
                    }
                    verifyIsolation(helper, service, single);
                    cleanup.run();
                    AcademyCraft.LOGGER.info("TEMPORAL_REPLAY_ADAPTERS_GAME_TEST_PASSED");
                })
                .thenSucceed();
    }

    private static void verifyOwnership(GameTestHelper helper, TemporalReplayAdapter.Registration registration) {
        try {
            TemporalAuthorityGameTests.closeFromForeignArtifact(registration);
            helper.assertTrue(false, "Foreign adapter close succeeded");
        } catch (InvocationTargetException expected) {
            helper.assertTrue(expected.getCause() instanceof SecurityException, "Wrong foreign close error");
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static void verifyIsolation(GameTestHelper helper, TemporalService service, TemporalScope single) {
        var broken = new Channel() {
            @Override public byte[] capture(@NonNull Entity entity) {
                throw new IllegalStateException("Test adapter failure");
            }
        };
        var oversized = new Channel() {
            @Override public byte[] capture(@NonNull Entity entity) {
                return new byte[MAX_SAMPLE_BYTES + 1];
            }
        };
        var good = new Channel();
        try (var a = service.registerReplayAdapter(AcademyCraft.academy("test/error"), EntityTypes.HUSK, broken);
             var b = service.registerReplayAdapter(AcademyCraft.academy("test/limit"), EntityTypes.HUSK, oversized);
             var c = service.registerReplayAdapter(AcademyCraft.academy("test/good"), EntityTypes.HUSK, good);
             var session = service.record(single, 4, TemporalTimeline.Profile.WORLD)) {
            helper.assertTrue(good.reads == 1 && session.skippedChanges() == 2
                    && session.mode() == TemporalTimeline.Mode.RECORDING, "Adapter failures escaped their channel");
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Temporal replay adapters"); }
    }
}
