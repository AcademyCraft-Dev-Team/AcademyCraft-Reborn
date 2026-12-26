package org.academy.internal.common.ability.spatial;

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
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.jspecify.annotations.NonNull;

import java.util.List;

/** Run with -PacademyGameTests=academy:zero_dimension_entity_transfer. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class ZeroDimensionTransferGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("zero_dimension_entity_transfer_function");
    @SubscribeEvent private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }
    @SubscribeEvent private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("zero_dimension_entity_transfer"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 160, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }
    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> data) { super(data); }
        @Override public void run(GameTestHelper helper) {
            var caster = helper.spawn(EntityTypes.COW, 2.5f, 3, 5.5f);
            caster.setNoAi(true);
            caster.setNoGravity(true);
            try {
                ZeroDimensionTransferValidation.exercise(helper.getLevel(), caster,
                        helper.absoluteVec(new Vec3(6.5, 3, 5.5)));
            } catch (AssertionError failure) {
                helper.fail(failure.getMessage());
                return;
            }
            helper.succeed();
        }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("zero dimension entity transfer"); }
    }
}
