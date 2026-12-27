package org.academy.internal.server.time.gametest;

import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.*;
import org.academy.api.common.gametest.GameTestData;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * End-to-end validation for NeoForge tick-event interoperability.
 */
@GameTestHolder("academy")
public final class TemporalTickEventCompatibilityGameTests {

    private TemporalTickEventCompatibilityGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalTickEventCompatibilityGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("time/tick_event_compatibility"));
        var data = GameTestData.of(
                environment,
                ResourceLocation.withDefaultNamespace("empty"),
                60,
                0,
                true,
                Rotation.NONE,
                false,
                1,
                1,
                false,
                16
        );
        event.registerTest(
                AcademyCraft.academy("time_tick_event_compatibility"),
                new TemporalTickEventCompatibilityTestInstance(data)
        );
    }

    private static void runCompatibilityTest(GameTestHelper helper) {
        var target = new ArmorStand(EntityType.ARMOR_STAND, helper.getLevel());
        target.setPos(helper.absoluteVec(new Vec3(1, 2, 1)));
        new CompatibilitySession(helper, target).start();
    }

    private static final class CompatibilitySession {
        private final GameTestHelper helper;
        private final Entity target;
        private final TickEventProbe probe;
        @Nullable
        private TemporalFieldLease activeLease;
        private boolean probeRegistered;
        private int entityPreAtPause;
        private int entityPostAtPause;
        private int serverPreAtPause;
        private int levelPreAtPause;
        private int entityPreAtResume;
        private int entityPreAtAcceleration;
        private int entityPostAtAcceleration;

        private CompatibilitySession(GameTestHelper helper, Entity target) {
            this.helper = helper;
            this.target = target;
            probe = new TickEventProbe(target);
        }

        private void start() {
            NeoForge.EVENT_BUS.register(probe);
            probeRegistered = true;
            helper.runAtTickTime(59L, this::cleanup);
            helper.startSequence()
                    .thenWaitUntil(this::awaitBaseline)
                    .thenExecute(() -> guarded(this::beginPause));
        }

        private void awaitBaseline() {
            helper.assertTrue(
                    probe.serverPreTicks > 0 && probe.levelPreTicks > 0,
                    "NeoForge server or level tick events were not dispatched"
            );
            helper.assertTrue(
                    probe.entityPreTicks > 0 && probe.entityPostTicks > 0,
                    "NeoForge entity tick events were not dispatched"
            );
        }

        private void beginPause() {
            activeLease = TemporalApi.get(helper.getLevel().getServer())
                    .acquireField(TemporalField.pause(
                            TemporalScope.dimension(
                                    helper.getLevel().dimension()
                            ),
                            TemporalChannel.worldSimulation(),
                            TemporalPauseSource.ACADEMY_PAUSE
                    ));
            entityPreAtPause = probe.entityPreTicks;
            entityPostAtPause = probe.entityPostTicks;
            serverPreAtPause = probe.serverPreTicks;
            levelPreAtPause = probe.levelPreTicks;
            helper.runAfterDelay(3L, () -> guarded(this::validatePause));
        }

        private void validatePause() {
            helper.assertTrue(
                    probe.serverPreTicks > serverPreAtPause,
                    "ServerTickEvent stopped during temporal pause"
            );
            helper.assertTrue(
                    probe.levelPreTicks > levelPreAtPause,
                    "LevelTickEvent stopped during temporal pause"
            );
            helper.assertValueEqual(
                    probe.entityPreTicks,
                    entityPreAtPause,
                    "EntityTickEvent.Pre bypassed temporal pause"
            );
            helper.assertValueEqual(
                    probe.entityPostTicks,
                    entityPostAtPause,
                    "EntityTickEvent.Post bypassed temporal pause"
            );
            closeActiveLease();
            entityPreAtResume = probe.entityPreTicks;
            helper.runAfterDelay(3L, () -> guarded(this::validateResume));
        }

        private void validateResume() {
            helper.assertTrue(
                    probe.entityPreTicks > entityPreAtResume,
                    "EntityTickEvent did not resume after temporal pause"
            );
            activeLease = TemporalApi.get(helper.getLevel().getServer())
                    .acquireField(new TemporalField(
                            TemporalScope.entities(Set.of(target.getUUID())),
                            Set.of(TemporalChannel.ENTITY),
                            2.0D,
                            TemporalPauseSource.ACADEMY_PAUSE
                    ));
            probe.cancelEntityTicks = true;
            entityPreAtAcceleration = probe.entityPreTicks;
            entityPostAtAcceleration = probe.entityPostTicks;
            helper.runAfterDelay(
                    3L,
                    () -> guarded(this::validateAccelerationAndCancellation)
            );
        }

        private void validateAccelerationAndCancellation() {
            helper.assertTrue(
                    probe.entityPreTicks - entityPreAtAcceleration >= 5,
                    "Accelerated logical ticks did not dispatch EntityTickEvent.Pre"
            );
            helper.assertValueEqual(
                    probe.entityPostTicks,
                    entityPostAtAcceleration,
                    "Canceled accelerated tick dispatched EntityTickEvent.Post"
            );
            cleanup();
            helper.succeed();
        }

        private void guarded(Runnable action) {
            try {
                action.run();
            } catch (RuntimeException | Error throwable) {
                cleanup();
                throw throwable;
            }
        }

        private void cleanup() {
            closeActiveLease();
            if (probeRegistered) {
                NeoForge.EVENT_BUS.unregister(probe);
                probeRegistered = false;
            }
            target.discard();
        }

        private void closeActiveLease() {
            if (activeLease == null) return;
            if (activeLease.isActive()) activeLease.close();
            activeLease = null;
        }
    }

    private static final class TickEventProbe {
        private final Entity target;
        private final ServerLevel targetLevel;
        private int serverPreTicks;
        private int levelPreTicks;
        private int entityPreTicks;
        private int entityPostTicks;
        private boolean cancelEntityTicks;

        private TickEventProbe(Entity target) {
            this.target = target;
            targetLevel = (ServerLevel) target.level();
        }

        @SubscribeEvent
        public void onServerTick(ServerTickEvent.Pre event) {
            if (event.getServer() == targetLevel.getServer()) serverPreTicks++;
        }

        @SubscribeEvent
        public void onLevelTick(LevelTickEvent.Pre event) {
            if (event.getLevel() != targetLevel) return;
            levelPreTicks++;
            targetLevel.tickNonPassenger(target);
        }

        @SubscribeEvent
        public void onEntityTickPre(EntityTickEvent.Pre event) {
            if (event.getEntity() != target) return;
            entityPreTicks++;
            if (cancelEntityTicks) event.setCanceled(true);
        }

        @SubscribeEvent
        public void onEntityTickPost(EntityTickEvent.Post event) {
            if (event.getEntity() == target) entityPostTicks++;
        }
    }

    private static final class TemporalTickEventCompatibilityTestInstance
            extends GameTestData.Instance {

        private TemporalTickEventCompatibilityTestInstance(
                GameTestData info
        ) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            runCompatibilityTest(helper);
        }

    }
}
