package org.academy.internal.server.time.gametest;

import java.util.Collection;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import org.academy.AcademyCraft;
import org.academy.api.server.time.*;
import org.academy.api.common.gametest.GameTestData;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * End-to-end validation for scheduled-tick pause and resume rebasing.
 */
@GameTestHolder("academy")
public final class TemporalScheduledTickGameTests {
    private static final long ORIGINAL_DELAY = 40L;
    private static final long SUB_TICK_ORDER = -23L;

    private TemporalScheduledTickGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalScheduledTickGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("time/scheduled_tick_pause_resume"));
        var data = GameTestData.of(
                environment,
                ResourceLocation.withDefaultNamespace("empty"),
                30,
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
                AcademyCraft.academy("time_scheduled_tick_pause_resume"),
                new TemporalScheduledTickTestInstance(data)
        );
    }

    private static void runPauseResumeTest(GameTestHelper helper) {
        var level = helper.getLevel();
        var position = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.setBlock(1, 1, 1, Blocks.STONE);
        var blockQueue = level.getBlockTicks();
        var fluidQueue = level.getFluidTicks();
        var initialNow = level.getGameTime();
        blockQueue.schedule(new ScheduledTick<>(
                Blocks.STONE,
                position,
                initialNow + ORIGINAL_DELAY,
                TickPriority.HIGH,
                SUB_TICK_ORDER
        ));
        fluidQueue.schedule(new ScheduledTick<>(
                Fluids.WATER,
                position,
                initialNow + ORIGINAL_DELAY,
                TickPriority.HIGH,
                SUB_TICK_ORDER
        ));

        var lease = TemporalApi.get(level.getServer()).acquireField(
                TemporalField.pause(
                        TemporalScope.sphere(
                                level.dimension(),
                                Vec3.atCenterOf(position),
                                4.0D
                        ),
                        Set.of(
                                TemporalChannel.SCHEDULED_BLOCK,
                                TemporalChannel.SCHEDULED_FLUID
                        ),
                        TemporalPauseSource.ACADEMY_PAUSE
                )
        );
        try {
            var pausedBlockTick = findTick(
                    blockQueue,
                    position,
                    Blocks.STONE
            );
            var pausedFluidTick = findTick(
                    fluidQueue,
                    position,
                    Fluids.WATER
            );
            if (pausedBlockTick == null) {
                throw new GameTestAssertException("Paused block tick disappeared");
            }
            if (pausedFluidTick == null) {
                throw new GameTestAssertException("Paused fluid tick disappeared");
            }
            helper.assertValueEqual(
                    pausedBlockTick.triggerTick(),
                    initialNow + 1L,
                    "Pause did not park the block tick"
            );
            helper.assertValueEqual(
                    pausedFluidTick.triggerTick(),
                    initialNow + 1L,
                    "Pause did not park the fluid tick"
            );
            assertOrdering(helper, pausedBlockTick);
            assertOrdering(helper, pausedFluidTick);
        } catch (RuntimeException | Error throwable) {
            lease.close();
            throw throwable;
        }

        helper.runAfterDelay(5L, () -> {
            try {
                var pausedBlockTick = findTick(
                        blockQueue,
                        position,
                        Blocks.STONE
                );
                var pausedFluidTick = findTick(
                        fluidQueue,
                        position,
                        Fluids.WATER
                );
                if (pausedBlockTick == null) {
                    throw new GameTestAssertException("Block tick executed during temporal pause");
                }
                if (pausedFluidTick == null) {
                    throw new GameTestAssertException("Fluid tick executed during temporal pause");
                }
                assertOrdering(helper, pausedBlockTick);
                assertOrdering(helper, pausedFluidTick);

                lease.close();
                var resumedAt = level.getGameTime();
                var resumedBlockTick = findTick(
                        blockQueue,
                        position,
                        Blocks.STONE
                );
                var resumedFluidTick = findTick(
                        fluidQueue,
                        position,
                        Fluids.WATER
                );
                if (resumedBlockTick == null) {
                    throw new GameTestAssertException("Resumed block tick disappeared");
                }
                if (resumedFluidTick == null) {
                    throw new GameTestAssertException("Resumed fluid tick disappeared");
                }
                helper.assertValueEqual(
                        resumedBlockTick.triggerTick(),
                        resumedAt + ORIGINAL_DELAY,
                        "Resume did not restore the block delay"
                );
                helper.assertValueEqual(
                        resumedFluidTick.triggerTick(),
                        resumedAt + ORIGINAL_DELAY,
                        "Resume did not restore the fluid delay"
                );
                assertOrdering(helper, resumedBlockTick);
                assertOrdering(helper, resumedFluidTick);
                helper.succeed();
            } finally {
                if (lease.isActive()) lease.close();
                var area = BoundingBox.fromCorners(position, position);
                blockQueue.clearArea(area);
                fluidQueue.clearArea(area);
            }
        });
    }

    private static <T> @Nullable ScheduledTick<T> findTick(
            LevelTicks<T> queue,
            BlockPos position,
            T expectedType
    ) {
        var containers = queue.allContainers;
        for (var container : containers.values()) {
            var found = container.getAll()
                    .filter(tick -> tick.type() == expectedType)
                    .filter(tick -> tick.pos().equals(position))
                    .findFirst();
            if (found.isPresent()) return found.get();
        }
        return null;
    }

    private static void assertOrdering(
            GameTestHelper helper,
            ScheduledTick<?> tick
    ) {
        helper.assertValueEqual(
                tick.priority(),
                TickPriority.HIGH,
                "Scheduled tick priority changed"
        );
        helper.assertValueEqual(
                tick.subTickOrder(),
                SUB_TICK_ORDER,
                "Scheduled tick sub-order changed"
        );
    }

    private static final class TemporalScheduledTickTestInstance
            extends GameTestData.Instance {

        private TemporalScheduledTickTestInstance(
                GameTestData info
        ) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            runPauseResumeTest(helper);
        }

    }
}
