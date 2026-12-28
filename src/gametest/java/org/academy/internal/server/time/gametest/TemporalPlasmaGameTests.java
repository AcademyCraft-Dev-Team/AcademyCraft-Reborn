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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.event.SkillExecutionStartEvent;
import org.academy.api.common.vfx.PlasmaChargeVisuals;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalField;
import org.academy.api.server.time.TemporalFieldLease;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.time.TemporalScope;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.skill.Plasma;
import org.academy.internal.server.time.TemporalRuntime;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalPlasmaGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_plasma_charge_function");
    private static final int TIMEOUT_TICKS = 160;
    private static final TemporalPauseSource PAUSE_SOURCE = TemporalPauseSource.ACADEMY_PAUSE;

    private TemporalPlasmaGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(
                AcademyCraft.academy("time/plasma_charge"),
                new TestEnvironmentDefinition.AllOf(List.of())
        );
        // The save-wide pause must run in its own batch.
        event.registerTest(AcademyCraft.academy("time_plasma_charge"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), TIMEOUT_TICKS, 0, true,
                Rotation.NONE, false, 1, 1, false, 16
        )));
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(@NonNull GameTestHelper helper) {
            var player = TemporalPlayerTickGameTests.createPlayer(helper, "time-plasma-");
            new Scenario(helper, player).start();
        }

        @Override
        public @NonNull MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }

        @Override
        protected @NonNull MutableComponent typeDescription() {
            return Component.literal("Plasma charge and travel through stopped time");
        }
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final ServerPlayer player;
        private final TemporalRuntime temporal;
        private final List<Integer> paidAt = new ArrayList<>();
        private final Consumer<SkillExecutionStartEvent> paymentListener = this::onPayment;
        private @Nullable TemporalFieldLease field;
        private @Nullable UUID immunity;
        private @Nullable Plasma activePlasma;
        private final ChunkPos flightChunk;
        private boolean ownsChunkTicket;
        private int chargeStartedAt;
        private long pausedGameTime;
        private boolean cleaned;

        private Scenario(GameTestHelper helper, ServerPlayer player) {
            this.helper = helper;
            this.player = player;
            temporal = (TemporalRuntime) TemporalApi.get(player);
            flightChunk = player.chunkPosition();
        }

        private void start() {
            NeoForge.EVENT_BUS.addListener(paymentListener);
            helper.runAtTickTime(TIMEOUT_TICKS - 1L, this::cleanup);
            guarded(() -> {
                var skill = Skills.PLASMA_GENERATION.get();
                var ability = AbilitySystemServer.getSystem(player);
                var playerId = player.getUUID();
                ability.setPlayerAbilityCategory(playerId, skill.getCategory());
                ability.setPlayerLevel(playerId, 5);
                ability.setPlayerBaseMaxCP(playerId, 100_000);
                ability.setPlayerAvailableCP(playerId, 100_000);
                ability.addPlayerSkill(player, skill.getKeyString());
                helper.assertTrue(skill.isEnabled(player), "Plasma Generation must be enabled for the fixture");
                helper.assertTrue(!skill.hasProficiencyMilestone(player, 2),
                        "Fixture must use the default charge thresholds");
                // Keep both the elevated focus and the flight in one ticking chunk.
                ownsChunkTicket = helper.getLevel().setChunkForced(flightChunk.x(), flightChunk.z(), true);
                player.setPos(flightChunk.getMiddleBlockX() + 0.5D, player.getY(), flightChunk.getMiddleBlockZ() + 0.5D);
                player.setXRot(-90.0F);
                after(3, this::beginPause);
            });
        }

        private void beginPause() {
            field = temporal.acquireField(TemporalField.pause(
                    TemporalScope.save(), TemporalChannel.worldSimulation(), PAUSE_SOURCE
            ));
            pausedGameTime = helper.getLevel().getGameTime();
            helper.assertTrue(temporal.effectiveScale(player, TemporalChannel.ENTITY) == 0.0D,
                    "Non-immune survival player must be frozen");
            helper.assertTrue(!PlasmaGeneration.Server.startCharge(player) && ownedPlasmas().isEmpty(),
                    "Hard-stopped player must not start a new Plasma charge");
            grantImmunity();
            beginCharge();
            after(20, this::pauseCharge);
        }

        private void pauseCharge() {
            assertCharge(20, List.of(20));
            revokeImmunity();
            var progress = plasma().getGatherProgress();
            after(8, () -> {
                helper.assertValueEqual(playTime() - chargeStartedAt, 20, "Unprotected charge owner kept ticking");
                helper.assertValueEqual(plasma().getGatherProgress(), progress, "Frozen player gained charge");
                helper.assertValueEqual(paidAt, List.of(20), "Frozen player still paid charge CP");
                grantImmunity();
                after(PlasmaGeneration.TICKS_PER_STAGE - 21, this::releaseTooEarly);
            });
        }

        private void releaseTooEarly() {
            var almost = PlasmaGeneration.TICKS_PER_STAGE - 1;
            assertCharge(almost, List.of(20));
            var plasma = plasma();
            PlasmaGeneration.Server.releaseCharge(player);
            after(2, () -> {
                helper.assertTrue(plasma.isRemoved() && !plasma.isLaunched(),
                        "Releasing just below stage one must discard the charge");
                beginCharge();
                after(PlasmaGeneration.TICKS_PER_STAGE, this::releaseAtStageOne);
            });
        }

        private void releaseAtStageOne() {
            var stage = PlasmaGeneration.TICKS_PER_STAGE;
            assertCharge(stage, List.of(20, 40));
            var plasma = plasma();
            var progress = plasma.getGatherProgress();
            var origin = plasma.position();
            var ticks = plasma.tickCount;
            PlasmaGeneration.Server.releaseCharge(player);
            after(1, () -> {
                helper.assertTrue(plasma.isLaunched() && !plasma.isRemoved(),
                        "Immune owner must launch at exactly stage one while the world is stopped");
                helper.assertValueEqual(plasma.getLaunchScale(), PlasmaChargeVisuals.formation(progress),
                        "Launch visuals must use the settled charge at release");
                var launchDelay = plasma.visualLaunchDelay();
                helper.assertTrue(launchDelay > 0, "Plasma must retain its initial launch delay");
                after(6, () -> verifyHeldFlight(origin, ticks, launchDelay));
            });
        }

        private void verifyHeldFlight(Vec3 origin, int ticks, int launchDelay) {
            var plasma = plasma();
            helper.assertValueEqual(helper.getLevel().getGameTime(), pausedGameTime, "World clock resumed during charge");
            helper.assertValueEqual(plasma.tickCount, ticks, "Projectile inherited its owner's time immunity");
            helper.assertValueEqual(plasma.position(), origin, "Projectile moved during a hard pause");
            helper.assertValueEqual(plasma.visualLaunchDelay(), launchDelay, "Launch delay elapsed during a hard pause");
            closeField();
            field = temporal.acquireField(new TemporalField(
                    TemporalScope.entities(Set.of(plasma.getUUID())), Set.of(TemporalChannel.ENTITY), 0.5D, PAUSE_SOURCE
            ));
            var expectedMovementTicks = 2;
            var expectedTicks = launchDelay + expectedMovementTicks;
            after(expectedTicks * 2, () -> {
                assertFlight(origin, ticks, expectedTicks, expectedMovementTicks);
                closeField();
                var halfSpeedPosition = plasma.position();
                var halfSpeedTicks = plasma.tickCount;
                after(3, () -> {
                    assertFlight(halfSpeedPosition, halfSpeedTicks, 3, 3);
                    verifyFinalStepBoundary(plasma, expectedTicks);
                });
            });
        }

        private void verifyFinalStepBoundary(Plasma previous, int halfSpeedTicks) {
            previous.discard();
            var start = previous.position();
            var target = start.add(2.0D, 0.0D, 0.0D);
            var level = helper.getLevel();
            var shot = new Plasma(EntityTypes.PLASMA.get(), level);
            shot.setPos(start);
            activePlasma = shot;
            field = temporal.acquireField(TemporalField.pause(
                    TemporalScope.sphere(level.dimension(), start.add(1.0D, 0.0D, 0.0D), 0.25D),
                    Set.of(TemporalChannel.ENTITY), PAUSE_SOURCE
            ));
            helper.assertTrue(level.addFreshEntity(shot), "Short flight fixture must join the level");
            shot.launch(player.getUUID(), target, PlasmaGeneration.TRAVEL_SPEED, 0, 0, 0, false, 0);
            after(8, () -> {
                helper.assertTrue(!shot.isRemoved()
                                && Math.abs(shot.position().distanceTo(start) - 0.75D) < 1.0E-6D
                                && temporal.effectiveScale(shot, TemporalChannel.ENTITY) == 0.0D,
                        "A short final step must stop at the freeze boundary without exploding");
                closeField();
                after(2, () -> {
                    helper.assertTrue(shot.isRemoved() && shot.position().distanceToSqr(target) < 1.0E-12,
                            "The short flight must reach its original target and detonate after thawing");
                    AcademyCraft.LOGGER.info("TEMPORAL_PLASMA_GAME_TEST_PASSED stage=1 payments={} half_speed_ticks={}",
                            paidAt, halfSpeedTicks);
                    cleanup();
                    helper.succeed();
                });
            });
        }

        private void assertFlight(Vec3 start, int startTicks, int expectedTicks, int movementTicks) {
            var plasma = plasma();
            helper.assertTrue(!plasma.isRemoved(), "Plasma disappeared before completing the flight check");
            helper.assertValueEqual(plasma.tickCount - startTicks, expectedTicks,
                    "Plasma logic ticks must follow its own temporal field");
            var expectedDistance = movementTicks * PlasmaGeneration.TRAVEL_SPEED;
            helper.assertTrue(Math.abs(plasma.position().distanceTo(start) - expectedDistance) < 1.0E-6D,
                    "Plasma travel must advance once per projectile tick after its launch delay");
        }

        private void beginCharge() {
            paidAt.clear();
            chargeStartedAt = playTime();
            helper.assertTrue(PlasmaGeneration.Server.startCharge(player),
                    "Time-immune survival player must be able to start a charge");
            var plasmas = ownedPlasmas();
            helper.assertValueEqual(plasmas.size(), 1, "Charge must create exactly one Plasma");
            activePlasma = plasmas.getFirst();
        }

        private void assertCharge(int ticks, List<Integer> expectedPayments) {
            helper.assertValueEqual(helper.getLevel().getGameTime(), pausedGameTime, "World time must stay stopped");
            helper.assertValueEqual(playTime() - chargeStartedAt, ticks, "Caster did not run the expected logic ticks");
            helper.assertTrue(!plasma().isRemoved() && !plasma().isLaunched(), "Held charge must stay active");
            var expected = (float) ticks / PlasmaGeneration.MAX_CHARGE_TICKS;
            helper.assertTrue(Math.abs(plasma().getGatherProgress() - expected) < 1.0E-6F,
                    "Charge must follow the player's elapsed ticks while the world clock is frozen");
            helper.assertValueEqual(paidAt, expectedPayments, "Charge must pay CP every twenty player ticks");
        }

        private List<Plasma> ownedPlasmas() {
            var center = player.position();
            return helper.getLevel().getEntitiesOfClass(Plasma.class, new AABB(center, center).inflate(40.0D),
                    plasma -> plasma.getOwnerEntityId() == player.getId());
        }

        private Plasma plasma() {
            return Objects.requireNonNull(activePlasma);
        }

        private int playTime() {
            return TemporalPlayerTickGameTests.playTime(player);
        }

        private void onPayment(SkillExecutionStartEvent event) {
            var context = event.context();
            if (event.continuous() && context.player() == player && context.skill() == Skills.PLASMA_GENERATION.get()
                    && context.actualCost() > 0.0F) {
                // ServerPlayer.doTick awards play time after PlayerTickEvent.Post.
                paidAt.add(playTime() - chargeStartedAt + 1);
            }
        }

        private void grantImmunity() {
            immunity = temporal.addDebugImmunity(List.of(player), Set.of(PAUSE_SOURCE));
            helper.assertTrue(temporal.effectiveScale(player, TemporalChannel.ENTITY) == 1.0D,
                    "Time immunity must restore the survival player's own tick rate");
        }

        private void revokeImmunity() {
            if (immunity == null) return;
            temporal.removeDebugImmunity(immunity);
            immunity = null;
        }

        private void after(int ticks, Runnable action) {
            helper.startSequence().thenExecuteAfter(ticks, () -> guarded(action));
        }

        private void guarded(Runnable action) {
            try {
                action.run();
            } catch (RuntimeException | Error error) {
                cleanup();
                throw error;
            }
        }

        private void closeField() {
            if (field == null) return;
            if (field.isActive()) field.close();
            field = null;
        }

        private void cleanup() {
            if (cleaned) return;
            cleaned = true;
            closeField();
            revokeImmunity();
            NeoForge.EVENT_BUS.unregister(paymentListener);
            if (activePlasma != null && !activePlasma.isRemoved()) activePlasma.discard();
            if (ownsChunkTicket) helper.getLevel().setChunkForced(flightChunk.x(), flightChunk.z(), false);
            TemporalPlayerTickGameTests.removePlayer(player);
        }
    }
}
