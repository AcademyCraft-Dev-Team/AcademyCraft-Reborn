package org.academy.internal.server.time.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@EventBusSubscriber
@GameTestHolder("academy")
public final class TemporalLifecycleGameTests {
    private static final String XP_FIXTURE = "academy_temporal_xp_fixture";

    private TemporalLifecycleGameTests() {}

    @SubscribeEvent public static void fixedAward(LivingExperienceDropEvent event) {

        if (event.getEntity().getTags().contains(XP_FIXTURE)) event.setDroppedExperience(3);
    }

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalLifecycleGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/lifecycle"));
        var data = GameTestData.of(environment, ResourceLocation.withDefaultNamespace("empty"),
                100, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_lifecycle"), new Instance(data));
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final Set<UUID> tracked = new HashSet<>();
        private @Nullable TemporalTimeline timeline;
        private @Nullable Cow victim, discarded, born;
        private @Nullable Vec3 start;
        private @Nullable List<ItemEntity> drops;
        private @Nullable ExperienceOrb reward, unrelated;

        Scenario(GameTestHelper helper) {
            this.helper = helper;
            level = helper.getLevel();
        }

        void run() {
            helper.runAtTickTime(99, this::cleanup);
            victim = spawn(1, 1, false);
            start = victim.position();
            timeline = TemporalApi.get(victim).record(TemporalScope.entities(Set.of(victim.getUUID())),
                    64, TemporalTimeline.Profile.WORLD);
            helper.startSequence()
                    .thenExecuteAfter(2, checked(() -> {
                        var subject = Objects.requireNonNull(victim);
                        subject.setPos(Objects.requireNonNull(start).add(1, 0, 0));
                        subject.setHealth(4);
                    }))
                    .thenExecuteAfter(2, checked(this::killAndPause))
                    .thenExecuteAfter(1, checked(() -> Objects.requireNonNull(timeline).resume()))
                    .thenExecuteAfter(24, checked(this::rewindAfterRemoval))
                    .thenExecuteAfter(9, checked(this::verifyRevival))
                    .thenExecuteAfter(3, checked(() -> helper.assertTrue(Objects.requireNonNull(timeline).rewind(64, 4) >= 2,
                            "The revived subject did not resume recording")))
                    .thenExecuteAfter(2, checked(this::startRegion))
                    .thenExecuteAfter(2, checked(() -> {
                        Objects.requireNonNull(discarded).discard();
                        born = spawn(3, 3, true);
                        kill();
                        Objects.requireNonNull(drops).getFirst().discard();
                    }))
                    .thenExecuteAfter(24, checked(this::rewindAfterRemoval))
                    .thenExecuteAfter(9, checked(this::verifyRegion))
                    .thenSucceed();
        }

        private Cow spawn(int x, int z, boolean natural) {
            Cow cow;
            if (natural) {
                cow = new Cow(EntityType.COW, level);
                var position = helper.absolutePos(new BlockPos(x, 3, z));
                cow.moveTo(Vec3.atBottomCenterOf(position));
                EventHooks.finalizeMobSpawn(cow, level, level.getCurrentDifficultyAt(position), MobSpawnType.NATURAL, null);
                helper.assertTrue(level.addFreshEntity(cow), "Natural spawn fixture could not enter the level");
            } else {
                cow = helper.spawn(EntityType.COW, x, 3, z);
            }
            tracked.add(cow.getUUID());
            cow.setNoAi(true);
            cow.setNoGravity(true);
            if (natural) helper.assertTrue(cow.getSpawnType() == MobSpawnType.NATURAL
                    && !cow.isPersistenceRequired(), "Natural spawn fixture was not finalized");
            return cow;
        }

        private void kill() {
            var subject = Objects.requireNonNull(victim);
            subject.hurt(subject.damageSources().generic(), 100);
            helper.assertTrue(subject.isDeadOrDying(), "Expected a real lethal damage event");
            drops = level.getEntitiesOfClass(ItemEntity.class, subject.getBoundingBox().inflate(1));
            helper.assertTrue(!drops.isEmpty(), "Missing actual cow death drops");
            for (var drop : drops) {
                tracked.add(drop.getUUID());

                drop.setNoGravity(true);
                drop.setDeltaMovement(Vec3.ZERO);
            }
        }

        private void killAndPause() {
            var subject = Objects.requireNonNull(victim);
            subject.addTag(XP_FIXTURE);
            subject.lastHurtByPlayerTime = 100;
            kill();
            reward = orb(3);
            ExperienceOrb.award(level, subject.position(), 7);
            unrelated = orb(7);
            Objects.requireNonNull(timeline).pause();
        }

        private ExperienceOrb orb(int value) {
            var matches = level.getEntitiesOfClass(ExperienceOrb.class, Objects.requireNonNull(victim).getBoundingBox().inflate(1),
                    orb -> orb.getValue() == value);
            helper.assertValueEqual(matches.size(), 1, "Expected one orb with value " + value);
            var orb = matches.getFirst();
            tracked.add(orb.getUUID());
            orb.setNoGravity(true);
            orb.setDeltaMovement(Vec3.ZERO);
            return orb;
        }

        private void rewindAfterRemoval() {

            var subject = Objects.requireNonNull(victim);
            for (int i = 0; i < 20 && !subject.isRemoved(); i++) level.tickNonPassenger(subject);
            helper.assertTrue(level.getEntity(subject.getUUID()) == null, "Death animation never completed");
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.mode() == TemporalTimeline.Mode.RECORDING && active.rewind(64, 4) > 20,
                    "Timeline ended before it could reverse a completed death");
        }

        private void verifyRevival() {
            var subject = Objects.requireNonNull(victim);
            var revived = level.getEntity(subject.getUUID());
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.mode() == TemporalTimeline.Mode.PAUSED && active.availableTicks() == 0,
                    "Single-entity rewind did not reach the initial sample");
            helper.assertTrue(revived instanceof Cow cow && cow.getId() != subject.getId()
                            && cow.isAlive() && cow.getHealth() == cow.getMaxHealth()
                            && cow.position().distanceToSqr(Objects.requireNonNull(start)) < 1e-8,
                    "Missing same-UUID revival, pre-damage health or motion; skipped=" + active.skippedChanges());
            for (var drop : Objects.requireNonNull(drops)) {
                helper.assertTrue(drop.isRemoved() && level.getEntity(drop.getUUID()) == null,
                        "The restored subject kept its death loot");
            }
            var other = Objects.requireNonNull(unrelated);
            helper.assertTrue(Objects.requireNonNull(reward).isRemoved() && level.getEntity(other.getUUID()) == other,
                    "Death rollback did not distinguish the original and unrelated XP awards");
            active.resume();
            helper.assertTrue(TemporalApi.get(Objects.requireNonNull(revived)).effectiveScale(revived, TemporalChannel.ENTITY) == 1,
                    "Restored entity retained the timeline freeze");
            revived.setPos(Objects.requireNonNull(start).add(0, 0, 1));
        }

        private void startRegion() {
            var revived = level.getEntity(Objects.requireNonNull(victim).getUUID());
            var active = Objects.requireNonNull(timeline);
            if (active.mode() != TemporalTimeline.Mode.PAUSED
                    || revived == null || !(revived.position().distanceToSqr(Objects.requireNonNull(start)) < 1e-8)) {
                throw new GameTestAssertException("The new numeric entity ID broke the recording branch");
            }
            active.close();
            revived.discard();
            victim = spawn(1, 1, false);
            discarded = spawn(3, 1, false);
            var scope = TemporalScope.sphere(level.dimension(), victim.position().add(1, 0, 1), 2.75);
            timeline = TemporalApi.get(victim).record(scope, 64, TemporalTimeline.Profile.WORLD);
        }

        private void verifyRegion() {
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.mode() == TemporalTimeline.Mode.PAUSED && active.availableTicks() == 0,
                    "The regional rewind did not finish");
            var subject = Objects.requireNonNull(victim);
            helper.assertTrue(level.getEntity(subject.getUUID()) == null && active.skippedChanges() > 0,
                    "Missing death loot must prevent revival and report a conflict");
            var remainingDrops = Objects.requireNonNull(drops);
            for (var drop : remainingDrops.subList(1, remainingDrops.size())) {
                helper.assertTrue(level.getEntity(drop.getUUID()) == drop, "A refused revival consumed other loot");
            }
            helper.assertTrue(level.getEntity(Objects.requireNonNull(discarded).getUUID()) == null, "A discard was treated as a death");
            var newborn = Objects.requireNonNull(born);
            helper.assertTrue(newborn.isRemoved() && level.getEntity(newborn.getUUID()) == null,
                    "Rewinding past a natural spawn left the actor in the world");
            AcademyCraft.LOGGER.info("TEMPORAL_LIFECYCLE_GAME_TEST_PASSED skipped={}", active.skippedChanges());
            cleanup();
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
            if (timeline != null) timeline.close();
            for (var id : tracked) {
                var entity = level.getEntity(id);
                if (entity != null) entity.discard();
            }
        }
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { new Scenario(helper).run(); }
    }
}
