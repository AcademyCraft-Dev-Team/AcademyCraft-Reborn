package org.academy.validation;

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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.damagesource.DamageCompletionDeclaration;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SweepingComparison {
    private static final Identifier TYPE = AcademyCraft.academy("sweeping_comparison");
    private static final int CANDIDATES = 80;
    private static final int COMPLETIONS = 96;
    private static LivingEntity attacker;
    private static int originalHits;
    private static int splashHits;

    private SweepingComparison() {}

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> SweepTest.CODEC);
    }

    @SubscribeEvent
    public static void registerTest(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TYPE, new SweepTest(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void count(LivingIncomingDamageEvent event) {
        if (attacker == null || event.getSource().getEntity() != attacker) return;
        if (event.getSource().typeHolder().is(Identifier.fromNamespaceAndPath("enhanced_monster", "sweeping"))) {
            splashHits++;
        } else {
            originalHits++;
        }
    }

    private static final class SweepTest extends GameTestInstance {
        private static final MapCodec<SweepTest> CODEC = TestData.CODEC.xmap(SweepTest::new, SweepTest::info);

        private SweepTest(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            var sourceMob = helper.spawn(EntityTypes.COW, 7, 3, 8);
            var primary = helper.spawn(EntityTypes.COW, 8, 3, 8);
            sourceMob.setNoAi(true);
            primary.setNoAi(true);
            sourceMob.setNoGravity(true);
            primary.setNoGravity(true);
            for (int i = 0; i < CANDIDATES; i++) {
                var candidate = helper.spawn(EntityTypes.COW, 8 + i % 3 - 1, 3, 9 + i % 2);
                candidate.setNoAi(true);
                candidate.setNoGravity(true);
            }

            giveSweepingTrait(sourceMob);
            attacker = sourceMob;
            originalHits = 0;
            splashHits = 0;
            var source = helper.getLevel().damageSources().mobAttack(sourceMob);
            long start = System.nanoTime();
            for (int i = 0; i < COMPLETIONS; i++) {
                DamageCompletionDeclaration.publish(primary, source, 2, 2);
            }
            long publishMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            int immediate = originalHits + splashHits;
            helper.runAfterDelay(2, () -> {
                attacker = null;
                var variant = System.getProperty("academy.sweepVariant");
                AcademyCraft.getLogger().info(
                        "SWEEP_COMPARISON variant={} completions={} candidates={} publish_ms={} immediate={} original={} splash={}",
                        variant, COMPLETIONS, CANDIDATES, publishMillis, immediate, originalHits, splashHits);
                if ("new".equals(variant)) {
                    if (immediate != 0 || originalHits != 0 || splashHits != 64) {
                        throw new AssertionError("Expected 64 deferred hits with the dedicated splash source");
                    }
                } else if (immediate <= 64 || originalHits != immediate || splashHits != 0) {
                    throw new AssertionError("Expected uncapped synchronous hits with the original source");
                }
                helper.succeed();
            });
        }

        @SuppressWarnings("unchecked")
        private static void giveSweepingTrait(LivingEntity sourceMob) {
            try {
                var dataClass = Class.forName("net.Momo_EMT.enhanced_monster.capability.MobTraitAttachment");
                var supplier = (Supplier<AttachmentType<Object>>) dataClass.getField("MOB_TRAIT").get(null);
                var traits = sourceMob.getData(supplier.get());
                traits.getClass().getMethod("addTrait", String.class, int.class).invoke(traits, "EM_Effect_sweeping", 0);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError("Cannot set Enhanced Monster sweeping trait", error);
            }
        }

        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Enhanced Monster sweeping comparison"); }
    }
}
