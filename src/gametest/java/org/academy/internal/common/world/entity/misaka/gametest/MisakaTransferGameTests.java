package org.academy.internal.common.world.entity.misaka.gametest;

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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.internal.common.world.entity.EntityTypes;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.academy.internal.server.misaka.MisakaLoadedSisterIndex;
import org.jspecify.annotations.NonNull;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Uses the real transfer method and normal NeoForge cancellation; no lifecycle bypass. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class MisakaTransferGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("misaka_transfer_function");
    private static final ThreadLocal<Failure> FAILURE = new ThreadLocal<>();

    private MisakaTransferGameTests() {
    }

    @SubscribeEvent
    private static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    private static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("misaka_transfer"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("misaka_transfer_rollback"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 160, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    @SubscribeEvent
    private static void rejectDestination(EntityJoinLevelEvent event) {
        var failure = FAILURE.get();
        if (failure == null || event.getLevel() != failure.destination
                || !event.getEntity().getUUID().equals(failure.uuid)) return;
        failure.observed = true;
        if (failure.throwInstead) throw new DestinationFailure();
        event.setCanceled(true);
    }

    private static void attempt(GameTestHelper helper, MisakaSisterEntity sister, ServerLevel destination, boolean throwing) {
        var failure = new Failure(sister.getUUID(), destination, throwing);
        FAILURE.set(failure);
        try {
            var transition = new TeleportTransition(destination, new Vec3(8.5, 96, 8.5), Vec3.ZERO,
                    sister.getYRot(), sister.getXRot(), TeleportTransition.DO_NOTHING);
            if (throwing) {
                boolean propagated = false;
                try {
                    sister.teleport(transition);
                } catch (RuntimeException expected) {
                    propagated = true;
                }
                helper.assertTrue(propagated, "destination exception remains visible to caller");
            } else {
                helper.assertTrue(sister.teleport(transition) == sister, "cancelled transfer returns its restored source");
            }
        } finally {
            FAILURE.remove();
        }
        helper.assertTrue(failure.observed, "normal destination admission event was reached");
        verify(helper, sister, destination);
    }

    private static void verify(GameTestHelper helper, MisakaSisterEntity sister, ServerLevel destination) {
        helper.assertFalse(sister.isRemoved(), "failed transfer keeps source active");
        helper.assertTrue(sister.isAddedToLevel(), "failed transfer restores the NeoForge membership flag");
        helper.assertTrue(sister.level() == helper.getLevel(), "source remains in its original dimension");
        helper.assertTrue(helper.getLevel().getEntity(sister.getUUID()) == sister, "source UUID lookup restored");
        helper.assertTrue(helper.getLevel().getEntity(sister.getId()) == sister, "source numeric lookup restored");
        helper.assertTrue(destination.getEntity(sister.getUUID()) == null, "cancelled destination has no duplicate");
        helper.assertTrue(sister.getHealth() == 13.0f, "failed transfer preserves non-full health");
        helper.assertTrue(sister.getItemBySlot(EquipmentSlot.MAINHAND).is(Items.DIAMOND_SWORD)
                && sister.getItemBySlot(EquipmentSlot.MAINHAND).getCount() == 1,
                "failed transfer restores equipment cleared by vanilla Mob handoff");
        helper.assertTrue(MisakaLoadedSisterIndex.get(sister.getMisakaUuid(), sister.getSerial()) == sister,
                "roster identity remains attached to the unique source instance");
    }

    private static void rejectDirectExit(GameTestHelper helper, MisakaSisterEntity sister, ServerLevel destination) {
        try {
            var helperMethod = Mob.class.getDeclaredMethod("removeAfterChangingDimensions");
            helperMethod.setAccessible(true);
            helperMethod.invoke(sister);
            verify(helper, sister, destination);
            // Invoke the actual parent implementation as well, bypassing virtual dispatch.
            var lookup = MethodHandles.privateLookupIn(Entity.class, MethodHandles.lookup());
            lookup.findSpecial(Entity.class, "removeAfterChangingDimensions",
                    MethodType.methodType(void.class), Entity.class).invoke(sister);
            verify(helper, sister, destination);
        } catch (Throwable exception) {
            throw new AssertionError("Direct dimension-exit helper probe failed", exception);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }

        @Override public void run(GameTestHelper helper) {
            var destination = helper.getLevel().getServer().getLevel(Level.NETHER);
            helper.assertTrue(destination != null, "destination dimension exists");
            var sister = helper.spawn(EntityTypes.MISAKA_SISTER.get(), 2, 2, 2);
            sister.setNoAi(true);
            sister.setNoGravity(true);
            sister.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            helper.assertTrue(sister.hurtServer(helper.getLevel(), sister.damageSources().generic(), 7), "initial damage accepted");
            rejectDirectExit(helper, sister, destination);
            attempt(helper, sister, destination, false);
            attempt(helper, sister, destination, true);
            helper.runAfterDelay(3, () -> {
                verify(helper, sister, Objects.requireNonNull(destination));
                helper.succeed();
            });
        }

        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Misaka transfer rollback"); }
    }

    private static final class Failure {
        private final UUID uuid;
        private final ServerLevel destination;
        private final boolean throwInstead;
        private boolean observed;
        private Failure(UUID uuid, ServerLevel destination, boolean throwInstead) {
            this.uuid = uuid;
            this.destination = destination;
            this.throwInstead = throwInstead;
        }
    }

    private static final class DestinationFailure extends RuntimeException {
        private DestinationFailure() { super("Expected GameTest destination admission failure"); }
    }
}
