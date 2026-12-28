package org.academy.internal.server.time.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;

import java.util.Collection;
import java.util.Set;

/**
 * End-to-end validation for level-wide and spatial one-shot channels.
 */
@GameTestHolder("academy")
public final class TemporalLevelSubsystemGameTests {

    private TemporalLevelSubsystemGameTests() {
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalLevelSubsystemGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("time/level_subsystem_pause_resume"));
        var data = GameTestData.of(
                environment,
                ResourceLocation.withDefaultNamespace("empty"),
                40,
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
                AcademyCraft.academy("time_level_subsystem_pause_resume"),
                new TemporalLevelSubsystemTestInstance(data)
        );
    }

    private static void runPauseResumeTest(GameTestHelper helper) {
        var level = helper.getLevel();
        var inside = helper.absolutePos(new BlockPos(1, 1, 1));
        var outside = helper.absolutePos(new BlockPos(6, 1, 1));
        helper.setBlock(1, 1, 1, Blocks.SHULKER_BOX);
        helper.setBlock(6, 1, 1, Blocks.SHULKER_BOX);
        var insideBox = shulkerBox(helper, inside, "inside");
        var outsideBox = shulkerBox(helper, outside, "outside");
        var weatherData = (ServerLevelData) level.getLevelData();
        var weatherSnapshot = WeatherSnapshot.capture(level);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(true, level.getServer());
        weatherData.setClearWeatherTime(100);
        weatherData.setRainTime(1);
        weatherData.setThunderTime(1);
        weatherData.setRaining(false);
        weatherData.setThundering(false);

        var temporal = TemporalApi.get(level.getServer());
        var weatherLease = temporal.acquireField(TemporalField.pause(
                TemporalScope.dimension(level.dimension()),
                Set.of(TemporalChannel.WEATHER_AND_RAID),
                TemporalPauseSource.ACADEMY_PAUSE
        ));
        var blockEventLease = temporal.acquireField(TemporalField.pause(
                TemporalScope.sphere(
                        level.dimension(),
                        Vec3.atCenterOf(inside),
                        2.0D
                ),
                Set.of(TemporalChannel.BLOCK_EVENT),
                TemporalPauseSource.ACADEMY_PAUSE
        ));
        level.blockEvent(inside, Blocks.SHULKER_BOX, 1, 1);
        level.blockEvent(outside, Blocks.SHULKER_BOX, 1, 1);

        helper.runAfterDelay(3L, () -> {
            try {
                helper.assertValueEqual(
                        weatherData.getClearWeatherTime(),
                        100,
                        "Weather timer advanced during dimension pause"
                );
                helper.assertValueEqual(
                        insideBox.getAnimationStatus(),
                        ShulkerBoxBlockEntity.AnimationStatus.CLOSED,
                        "Block event inside the paused sphere was delivered"
                );
                helper.assertTrue(
                        outsideBox.getAnimationStatus()
                                != ShulkerBoxBlockEntity.AnimationStatus.CLOSED,
                        "Block event outside the paused sphere was suppressed"
                );
                weatherLease.close();
                blockEventLease.close();
                var resumedWeatherTime = weatherData.getClearWeatherTime();
                helper.runAfterDelay(3L, () -> finishResumeValidation(
                        helper,
                        inside,
                        outside,
                        insideBox,
                        resumedWeatherTime,
                        weatherSnapshot,
                        weatherLease,
                        blockEventLease
                ));
            } catch (RuntimeException | Error throwable) {
                cleanup(
                        level,
                        inside,
                        outside,
                        weatherSnapshot,
                        weatherLease,
                        blockEventLease
                );
                throw throwable;
            }
        });
    }

    private static void finishResumeValidation(
            GameTestHelper helper,
            BlockPos inside,
            BlockPos outside,
            ShulkerBoxBlockEntity insideBox,
            int resumedWeatherTime,
            WeatherSnapshot weatherSnapshot,
            TemporalFieldLease weatherLease,
            TemporalFieldLease blockEventLease
    ) {
        var level = helper.getLevel();
        var weatherData = (ServerLevelData) level.getLevelData();
        try {
            helper.assertTrue(
                    weatherData.getClearWeatherTime() < resumedWeatherTime,
                    "Weather timer did not resume after the field closed"
            );
            helper.assertTrue(
                    insideBox.getAnimationStatus()
                            != ShulkerBoxBlockEntity.AnimationStatus.CLOSED,
                    "Deferred block event was lost instead of resuming"
            );
        } finally {
            cleanup(
                    level,
                    inside,
                    outside,
                    weatherSnapshot,
                    weatherLease,
                    blockEventLease
            );
        }
        validateServerClockPause(helper);
    }

    private static void validateServerClockPause(GameTestHelper helper) {
        var level = helper.getLevel();
        var lease = TemporalApi.get(level.getServer()).acquireField(
                TemporalField.pause(
                        TemporalScope.save(),
                        Set.of(TemporalChannel.SERVER_CLOCK),
                        TemporalPauseSource.ACADEMY_PAUSE
                )
        );
        var pausedAt = level.getDayTime();
        helper.runAfterDelay(3L, () -> {
            try {
                helper.assertValueEqual(
                        level.getDayTime(),
                        pausedAt,
                        "Save clock advanced while its temporal channel was paused"
                );
            } finally {
                if (lease.isActive()) lease.close();
            }
            var resumedAt = level.getDayTime();
            helper.runAfterDelay(3L, () -> {
                try {
                    helper.assertTrue(
                            level.getDayTime() > resumedAt,
                            "Save clock did not resume after its field closed"
                    );
                } finally {
                    if (lease.isActive()) lease.close();
                }
                validateWorldBorderPause(helper);
            });
        });
    }

    private static void validateWorldBorderPause(GameTestHelper helper) {
        var level = helper.getLevel();
        var border = level.getWorldBorder();
        var originalSize = border.getSize();
        var lease = TemporalApi.get(level.getServer()).acquireField(
                TemporalField.pause(
                        TemporalScope.dimension(level.dimension()),
                        Set.of(TemporalChannel.WORLD_BORDER),
                        TemporalPauseSource.ACADEMY_PAUSE
                )
        );
        border.lerpSizeBetween(
                originalSize,
                originalSize - 32.0D,
                1_000L
        );
        var pausedRemaining = border.getLerpRemainingTime();
        helper.runAfterDelay(3L, () -> {
            try {
                helper.assertValueEqual(
                        border.getLerpRemainingTime(),
                        pausedRemaining,
                        "World border interpolation advanced during dimension pause"
                );
                lease.close();
                var resumedRemaining = border.getLerpRemainingTime();
                helper.runAfterDelay(3L, () -> {
                    try {
                        helper.assertTrue(
                                border.getLerpRemainingTime() < resumedRemaining,
                                "World border did not resume after its field closed"
                        );
                        helper.succeed();
                    } finally {
                        if (lease.isActive()) lease.close();
                        border.setSize(originalSize);
                    }
                });
            } catch (RuntimeException | Error throwable) {
                if (lease.isActive()) lease.close();
                border.setSize(originalSize);
                throw throwable;
            }
        });
    }

    private static ShulkerBoxBlockEntity shulkerBox(
            GameTestHelper helper,
            BlockPos position,
            String description
    ) {
        var blockEntity = helper.getLevel().getBlockEntity(position);
        if (!(blockEntity instanceof ShulkerBoxBlockEntity shulker)) {
            throw new GameTestAssertException("Missing " + description + " shulker box block entity");
        }
        return shulker;
    }

    private static void cleanup(
            ServerLevel level,
            BlockPos inside,
            BlockPos outside,
            WeatherSnapshot weatherSnapshot,
            TemporalFieldLease weatherLease,
            TemporalFieldLease blockEventLease
    ) {
        if (weatherLease.isActive()) weatherLease.close();
        if (blockEventLease.isActive()) blockEventLease.close();
        weatherSnapshot.restore(level);
        level.setBlockAndUpdate(inside, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(outside, Blocks.AIR.defaultBlockState());
    }

    private record WeatherSnapshot(
            int clearWeatherTime,
            int rainTime,
            int thunderTime,
            boolean raining,
            boolean thundering,
            boolean advanceWeather
    ) {
        private static WeatherSnapshot capture(
                ServerLevel level
        ) {
            var data = (ServerLevelData) level.getLevelData();
            return new WeatherSnapshot(
                    data.getClearWeatherTime(),
                    data.getRainTime(),
                    data.getThunderTime(),
                    data.isRaining(),
                    data.isThundering(),
                    level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE)
            );
        }

        private void restore(ServerLevel level) {
            var data = (ServerLevelData) level.getLevelData();
            data.setClearWeatherTime(clearWeatherTime);
            data.setRainTime(rainTime);
            data.setThunderTime(thunderTime);
            data.setRaining(raining);
            data.setThundering(thundering);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(advanceWeather, level.getServer());
        }
    }

    private static final class TemporalLevelSubsystemTestInstance
            extends GameTestData.Instance {

        private TemporalLevelSubsystemTestInstance(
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
