package org.academy.internal.common.entitycontrol.gametest;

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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.damage.LawDetonationDamageSource;
import org.academy.api.common.damage.SkillDamageSource;
import org.academy.api.server.entity.SimulatedLivingDeathEvent;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.entitycontrol.EntityControlApi;
import org.academy.internal.common.entitycontrol.HealthOffsetAccess;
import org.academy.internal.common.entitycontrol.TrueHealthOffsetRuntime;
import org.academy.api.common.gametest.GameTestData;
import org.academy.internal.common.world.damagesource.DamageTypes;
import org.academy.internal.common.world.damagesource.SkillDamageUtil;
import org.academy.internal.server.entity.CommittedDeathNotifications;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@EventBusSubscriber
public final class TrueHealthOffsetGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("true_health_offset_function");

    private TrueHealthOffsetGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> OffsetTest.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("true_health_offset"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                460, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("true_health_offset"), new OffsetTest(data));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var types = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE);
        var cta = new DamageSource(types.getOrThrow(DamageTypes.CTA));
        var dm = new LawDetonationDamageSource(SkillDamageSource.from(
                new DamageSource(types.getOrThrow(DamageTypes.DM_DAMAGE)), Skills.ARC_GENERATE.get()));

        var locked = new LockedCow(level);
        locked.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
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
        ordinary.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        ordinary.setHealth(100);
        helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(ordinary, cta, 30), "Normal CTA must commit");
        close(helper, 70, ordinary.getHealth(), "Successful write is not subtracted twice");
        ordinary.heal(10);
        close(helper, 80, ordinary.getHealth(), "Vanilla healing writes through");
        ordinary.damageCooldownTime = 0;
        ordinary.hurtServer(level, ordinary.damageSources().generic(), 10);
        close(helper, 70, ordinary.getHealth(), "Ordinary damage uses effective health");
        ordinary.setHealth(100);
        close(helper, 70, ordinary.getHealth(), "Rollback cannot undo committed ordinary damage");

        var saved = locked.getPersistentData().copy();
        var restored = new LockedCow(level);
        restored.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        restored.setHealth(100);
        restored.locked = true;
        restored.setNoAi(true);
        restored.setNoGravity(true);
        restored.setPos(helper.absoluteVec(new Vec3(7, 2, 3)));
        restored.getPersistentData().merge(saved);
        level.addFreshEntity(restored);
        close(helper, 60, restored.getHealth(), "Serialized state restores with a new instance mask");

        var lethal = helper.spawn(EntityTypes.COW, 9, 2, 3);
        var deathCount = new AtomicInteger();
        Consumer<LivingDeathEvent> countDeath = event -> {
            if (event.getEntity() == lethal) deathCount.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(countDeath);
        try {
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(lethal, cta, 100), "Lethal CTA must commit");
            helper.assertTrue(deathCount.get() == 1, "Vanilla death must notify listeners once");
        } finally {
            NeoForge.EVENT_BUS.unregister(countDeath);
        }
        helper.assertTrue(lethal.isDeadOrDying(), "Projected zero must enter death");
        var lethalState = ((HealthOffsetAccess) lethal).academy$getHealthOffset();
        helper.assertTrue(lethalState != null && lethalState.dead, "Death freezes projection");

        var protectedCow = helper.spawn(EntityTypes.COW, 11, 2, 3);
        protectedCow.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(Items.TOTEM_OF_UNDYING));
        var notifications = new ArrayList<LivingDeathEvent>();
        Consumer<LivingDeathEvent> cancelNotification = event -> {
            if (event.getEntity() != protectedCow) return;
            notifications.add(event);
            event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(cancelNotification);
        try {
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(protectedCow, cta, 100), "Totem hit must commit");
            helper.assertTrue(protectedCow.getHealth() > 0 && !protectedCow.isDeadOrDying(), "Totem must restore life");
            helper.assertTrue(((HealthOffsetAccess) protectedCow).academy$getHealthOffset() == null,
                    "Totem must clear zero projection");
            helper.assertTrue(protectedCow.getMainHandItem().isEmpty(), "Totem must be consumed");
            helper.assertTrue(notifications.isEmpty(), "Totem must prevent death notification");
            helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(protectedCow, cta, 100),
                    "Follow-up lethal hit must commit");
            helper.assertTrue(protectedCow.isDeadOrDying(), "Consumed totem cannot protect twice");
            helper.assertTrue(notifications.size() == 1 && notifications.getFirst() instanceof SimulatedLivingDeathEvent
                            && !notifications.getFirst().isCanceled(),
                    "Committed death must send one non-cancellable notification");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelNotification);
        }

        var previousHit = ((HealthOffsetAccess) (Object) locked).academy$getHealthOffset().lastHit;
        helper.assertTrue(!SkillDamageUtil.applyVerifiedTrueHealth(locked, cta, 0), "Zero damage is rejected");
        helper.assertTrue(((HealthOffsetAccess) (Object) locked).academy$getHealthOffset().lastHit == previousHit,
                "Invalid damage cannot refresh the deadline");

        Consumer<LivingHealEvent> cancelHeal =
                event -> {
                    if (event.getEntity() == locked) event.setCanceled(true);
                };
        NeoForge.EVENT_BUS.addListener(cancelHeal);
        try {
            locked.heal(50);
            close(helper, 60, locked.getHealth(), "Canceled healing must not release offset");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancelHeal);
        }

        var opaque = new Cow(EntityTypes.COW, level) {
            @Override
            public float getHealth() {
                return 100;
            }

            @Override
            public void setHealth(float value) {
            }
        };
        opaque.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        try {
            close(helper, 100, EntityControlApi.getTrueHealth(opaque), "Initial combat health");
            for (var hit = 1; hit <= 2; hit++) {
                helper.assertTrue(SkillDamageUtil.applyVerifiedTrueHealth(opaque, cta, 30),
                        "Verified damage must reach the combat reader");
                close(helper, 100, opaque.getHealth(), "Constant getter must remain unchanged");
                close(helper, 100 - hit * 30, EntityControlApi.getTrueHealth(opaque),
                        "Combat health must accumulate damage despite a constant getter");
            }
        } finally {
            TrueHealthOffsetRuntime.clear(opaque);
        }
        var enhanced = ModList.get().isLoaded("academy_hack");
        var inlined = Arrays.stream(LivingEntity.class.getDeclaredMethods())
                .noneMatch(method -> method.getName().contains("academy$inlineOffsetRead"));
        helper.assertTrue(inlined == enhanced, "Only the optional coremod should inline the health helper");
        helper.assertTrue(Arrays.stream(AttachmentType.class.getFields())
                .anyMatch(field -> field.getName().equals("defaultValueSupplier")),
                "The attachment default supplier must be public at runtime");

        var missed = helper.spawn(EntityTypes.COW, 13, 2, 3);
        var fallbackCount = new AtomicInteger();
        Consumer<LivingDeathEvent> countFallback = event -> {
            if (event.getEntity() != missed) return;
            helper.assertTrue(event instanceof SimulatedLivingDeathEvent, "Expected a committed notification");
            helper.assertTrue(CommittedDeathNotifications.stopDispatch(true, missed, cta) != enhanced,
                    "Only the optional coremod should prevent listener short circuits");
            fallbackCount.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(countFallback);
        try {
            CommittedDeathNotifications.runDeath(missed, cta, () -> missed.dead = true);
            helper.assertTrue(fallbackCount.get() == 1, "Missing vanilla death hook must be delivered once");
        } finally {
            NeoForge.EVENT_BUS.unregister(countFallback);
            missed.discard();
        }

        helper.runAfterDelay(199, () -> close(helper, 60, locked.getHealth(), "No release before ten seconds"));
        helper.runAfterDelay(300, () -> {
            close(helper, 80, locked.getHealth(), "Half of the offset releases after fifteen seconds");
            close(helper, 80, restored.getHealth(), "Reload retains the original deadline");
        });
        helper.runAfterDelay(402, () -> {
            close(helper, 100, locked.getHealth(), "Offset clears at twenty seconds");
            helper.assertTrue(((HealthOffsetAccess) (Object) locked).academy$getHealthOffset() == null,
                    "Expired state must be removed");
            locked.discard();
            restored.discard();
            helper.succeed();
        });
    }

    private static void close(GameTestHelper helper, float expected, float actual, String message) {
        helper.assertTrue(Float.isFinite(actual) && Math.abs(expected - actual) < 0.5f,
                message + ": expected " + expected + ", actual " + actual);
    }

    private static final class LockedCow extends Cow {
        private boolean locked;

        private LockedCow(Level level) {
            super(EntityTypes.COW, level);
        }

        @Override
        public void setHealth(float value) {
            if (!locked || value >= 100) super.setHealth(value);
        }

        @Override
        public void tick() {
            super.tick();
            if (locked) super.setHealth(100);
        }
    }

    private static final class OffsetTest extends GameTestInstance {
        private static final MapCodec<OffsetTest> CODEC = TestData.CODEC.xmap(OffsetTest::new, OffsetTest::info);

        private OffsetTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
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
            return Component.literal("True health projection");
        }
    }
}
