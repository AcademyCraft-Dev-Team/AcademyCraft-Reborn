package org.academy.internal.common.entitycontrol.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.damage.AbilityDamageService;
import org.academy.api.server.damage.HealthLossGuards;
import org.academy.api.server.entity.VitalSuppressionService;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.entitycontrol.*;
import org.academy.internal.common.world.damagesource.CTAEntityActuallyHurt;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.mixin.common.LivingHealthDataAccessor;
import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static org.academy.internal.common.entitycontrol.GameTestAttributes.requireAttribute;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TrueHealthOffsetGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("true_health_offset_function");
    private TrueHealthOffsetGameTests() {}

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> OffsetTest.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("true_health_offset"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = new TestData<>(environment, Identifier.withDefaultNamespace("empty"),
                460, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("true_health_offset"), new OffsetTest(data));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var types = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE);
        var cta = new DamageSource(types.getOrThrow(DamageTypes.CTA));
        var dm = new LawDetonationDamageSource(SkillDamageSource.from(
                new DamageSource(types.getOrThrow(DamageTypes.DM_DAMAGE)), Skills.DARKMATTER_CUT.get()));

        var locked = new LockedCow(level);
        requireAttribute(locked, Attributes.MAX_HEALTH).setBaseValue(100);
        locked.setHealth(100);
        locked.locked = true;
        locked.setNoAi(true);
        locked.setNoGravity(true);
        locked.setPos(helper.absoluteVec(new Vec3(3, 2, 3)));
        level.addFreshEntity(locked);
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(locked, cta, 30), "Rejected setter must use projection");
        close(helper, 100, EntityControlApi.getAuthoritativeHealth(locked), "Raw health remains locked");
        close(helper, 70, locked.getHealth(), "CTA projection");
        locked.tick();
        close(helper, 70, locked.getHealth(), "Subclass rollback after super.tick");
        locked.heal(10);
        close(helper, 80, locked.getHealth(), "Recognized healing releases projection");
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(locked, dm, 20), "DM detonation must share projection");
        close(helper, 60, locked.getHealth(), "DM accumulates from effective health");

        var ordinary = helper.spawn(EntityTypes.COW, 5, 2, 3);
        ordinary.setNoAi(true);
        requireAttribute(ordinary, Attributes.MAX_HEALTH).setBaseValue(100);
        ordinary.setHealth(100);
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(ordinary, cta, 30), "Normal CTA must commit");
        close(helper, 70, ordinary.getHealth(), "Successful write is not subtracted twice");
        ordinary.heal(10);
        close(helper, 80, ordinary.getHealth(), "Vanilla healing writes through");
        ordinary.invulnerableTime = 0;
        ordinary.hurtServer(level, ordinary.damageSources().generic(), 10);
        close(helper, 70, ordinary.getHealth(), "Ordinary damage uses effective health");
        ordinary.setHealth(100);
        close(helper, 70, ordinary.getHealth(), "Rollback cannot undo committed ordinary damage");

        var saved = locked.getPersistentData().copy();
        var restored = new LockedCow(level);
        requireAttribute(restored, Attributes.MAX_HEALTH).setBaseValue(100);
        restored.setHealth(100);
        restored.locked = true;
        restored.setNoAi(true);
        restored.setNoGravity(true);
        restored.setPos(helper.absoluteVec(new Vec3(7, 2, 3)));
        restored.getPersistentData().merge(saved);
        level.addFreshEntity(restored);
        close(helper, 60, restored.getHealth(), "Serialized state restores with a new instance mask");

        var lethal = helper.spawn(EntityTypes.COW, 9, 2, 3);
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(lethal, cta, 100), "Lethal CTA must commit");
        helper.assertTrue(lethal.isDeadOrDying(), "Projected zero must enter death");
        var lethalState = ((HealthOffsetAccess) lethal).academy$getHealthOffset();
        helper.assertTrue(lethalState != null && lethalState.dead, "Death freezes projection");

        var protectedCow = helper.spawn(EntityTypes.COW, 11, 2, 3);
        protectedCow.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(Items.TOTEM_OF_UNDYING));
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(protectedCow, cta, 100), "Totem hit must commit");
        helper.assertTrue(protectedCow.getHealth() == 0 && protectedCow.isDeadOrDying(),
                "Confirmed true-health death must remain committed after the totem callback");
        helper.assertTrue(protectedCow.getMainHandItem().isEmpty(), "CTA must remain lethal even after totem activation");
        var protectedState = ((HealthOffsetAccess) protectedCow).academy$getHealthOffset();
        helper.assertTrue(protectedState == null || protectedState.dead,
                "Completed true-health death freezes any retained offset");


        var canceled = helper.spawn(EntityTypes.COW, 12, 2, 5);
        Consumer<LivingDeathEvent> cancelDeath =
                event -> { if (event.getEntity() == canceled) event.setCanceled(true); };
        NeoForge.EVENT_BUS.addListener(cancelDeath);
        try {
            SkillDamageUtil.applyVerifiedTrueHealth(canceled, cta, 100);
            helper.assertTrue(canceled.getHealth() == 0 && canceled.isDeadOrDying(),
                    "Completed death remains committed after notification cancellation");
            var canceledState = ((HealthOffsetAccess) canceled).academy$getHealthOffset();
            helper.assertTrue(canceledState == null || canceledState.dead,
                    "Death notification cancellation retains the terminal offset state");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelDeath);
        }

        var health = (HealthOffsetAccess) (Object) locked;
        long previousHit = Objects.requireNonNull(health.academy$getHealthOffset()).lastHit;
        helper.assertTrue(!SkillDamageUtil.applyVerifiedTrueHealth(locked, cta, 0), "Zero damage is rejected");
        helper.assertTrue(Objects.requireNonNull(health.academy$getHealthOffset()).lastHit == previousHit,
                "Invalid damage cannot refresh the deadline");


        Consumer<LivingHealEvent> cancelHeal =
                event -> { if (event.getEntity() == locked) event.setCanceled(true); };
        NeoForge.EVENT_BUS.addListener(cancelHeal);
        try {
            locked.heal(50);
            close(helper, 60, locked.getHealth(), "Canceled healing must not release offset");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelHeal);
        }

        verifyDetachedDeath(helper, cta, dm);
        var detached = new Cow(EntityTypes.COW, level) {
            @Override public float getHealth() { return getMaxHealth(); }
        };
        requireAttribute(detached, Attributes.MAX_HEALTH).setBaseValue(100);
        detached.setHealth(100);
        detached.setNoAi(true);
        detached.setNoGravity(true);
        detached.setPos(ordinary.position());
        level.addFreshEntity(detached);
        var result = AbilityDamageService.applySource(level, detached,
                SkillDamageSource.from(cta, Skills.VECTOR_BLAST.get()), 30, 0);
        helper.assertTrue(result.applied() && result.healthLost() == 30, "Incorrect API receipt: " + result);
        detached.setHealth(100);
        close(helper, 70, EntityControlApi.getTrueHealth(detached), "Storage rollback erased a committed hit");
        helper.assertTrue(!VitalSuppressionService.isSuppressed(detached), "Ordinary CTA acquired a persistent lease");
        helper.assertTrue(Arrays.stream(LivingEntity.class.getDeclaredMethods())
                        .noneMatch(method -> method.getName().contains("academy$inlineOffsetRead")),
                "Runtime getHealth helper must have been removed after bytecode inlining");

        helper.runAfterDelay(199, () -> close(helper, 60, locked.getHealth(), "No release before ten seconds"));
        helper.runAfterDelay(300, () -> {
            close(helper, 80, locked.getHealth(), "Half of the offset releases after fifteen seconds");
            close(helper, 80, restored.getHealth(), "Reload retains the original deadline");
            close(helper, 85, CTAEntityActuallyHurt.readTrueHealth(detached), "Detached projection did not decay");
        });
        helper.runAfterDelay(402, () -> {
            close(helper, 100, locked.getHealth(), "Offset clears at twenty seconds");
            close(helper, 100, CTAEntityActuallyHurt.readTrueHealth(detached), "Detached projection did not expire");
            close(helper, 70, detached.getEntityData().get(
                    LivingHealthDataAccessor.academy$healthAccessor()),
                    "Offset decay refilled the physical health slot");
            helper.assertTrue(((HealthOffsetAccess) (Object) locked).academy$getHealthOffset() == null,
                    "Expired state must be removed");
            locked.discard();
            restored.discard();
            detached.discard();
            helper.succeed();
        });
    }

    private static void verifyDetachedDeath(GameTestHelper helper, DamageSource cta, DamageSource dm) {
        var level = helper.getLevel();
        var infinite = new Cow(EntityTypes.COW, level) {
            @Override public float getHealth() { return Float.POSITIVE_INFINITY; }
            @Override public void setHealth(float value) {}
        };
        requireAttribute(infinite, Attributes.MAX_HEALTH).setBaseValue(40);
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(infinite, cta, 10), "Infinite getter escaped CTA");
        close(helper, 30, CTAEntityActuallyHurt.readTrueHealth(infinite), "Use the finite maximum for infinite display");
        infinite.discard();
        var opaque = new Cow(EntityTypes.COW, level) {
            int deaths;
            @Override public float getHealth() { return 100; }
            @Override public void setHealth(float value) {}
            @Override public void die(@NonNull DamageSource source) {
                deaths++;
                super.die(source);
            }
        };
        requireAttribute(opaque, Attributes.MAX_HEALTH).setBaseValue(100);
        opaque.setPos(helper.absoluteVec(new Vec3(8, 2, 5)));
        level.addFreshEntity(opaque);
        var vec = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(DamageTypes.VEC));
        var hits = new ArrayList<Float>();
        Consumer<LivingDamageEvent.Post> listener =
                event -> { if (event.getEntity() == opaque) hits.add(event.getHealthDamage()); };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(opaque, cta, 30), "Refused CTA write");
            close(helper, 70, CTAEntityActuallyHurt.readTrueHealth(opaque), "Independent getter projection");
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(opaque, vec, 20), "Refused VEC write");
            close(helper, 50, CTAEntityActuallyHurt.readTrueHealth(opaque), "Repeated hits must accumulate");
            var guarded = HealthLossGuards.protectDeath(opaque, 1,
                    () -> SkillDamageUtil.applyVerifiedTrueHealth(opaque, dm, 100));
            helper.assertTrue(guarded.preventedDeath() && guarded.value() && opaque.isAlive(),
                    "Projection ignored death protection");
            close(helper, 1, CTAEntityActuallyHurt.readTrueHealth(opaque), "Post-guard health");
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(opaque, cta, 10), "Lethal CTA rejected");
            helper.assertTrue(!opaque.isAlive() && opaque.isDeadOrDying() && opaque.deaths == 1
                            && !SkillDamageUtil.applyVerifiedTrueHealth(opaque, vec, 1),
                    "Constant getter escaped death or accepted a second kill");
            close(helper, 0, CTAEntityActuallyHurt.readTrueHealth(opaque), "Committed zero");
            helper.assertTrue(hits.equals(List.of(30f, 20f, 49f, 1f)), "Incorrect damage receipts: " + hits);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            opaque.discard();
        }
    }

    private static void close(GameTestHelper helper, float expected, float actual, String message) {
        helper.assertTrue(Float.isFinite(actual) && Math.abs(expected - actual) < 0.5f,
                message + ": expected " + expected + ", actual " + actual);
    }

    private static final class LockedCow extends Cow {
        private boolean locked;
        private LockedCow(Level level) { super(EntityTypes.COW, level); }
        @Override public void setHealth(float value) {
            if (!locked || value >= 100) super.setHealth(value);
        }
        @Override public void tick() {
            super.tick();
            if (locked) super.setHealth(100);
        }
    }

    private static final class OffsetTest extends GameTestInstance {
        private static final MapCodec<OffsetTest> CODEC = TestData.CODEC.xmap(OffsetTest::new, OffsetTest::info);
        private OffsetTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("True health projection"); }
    }
}
