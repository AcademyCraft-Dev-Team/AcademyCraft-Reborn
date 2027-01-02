package org.academy.internal.server.time.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.*;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

@EventBusSubscriber
public final class TemporalLivingReplayGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_living_replay_function");

    private TemporalLivingReplayGameTests() {
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(AcademyCraft.academy("time/living_replay"),
                new TestEnvironmentDefinition.AllOf(List.of()));
        var data = GameTestData.of(environment, Identifier.withDefaultNamespace("empty"),
                40, 0, true, Rotation.NONE, false, 1, 1, false, 16);
        event.registerTest(AcademyCraft.academy("time_living_replay"), new Instance(data));
    }

    private static Mob actor(GameTestHelper helper, int x, int z) {
        var actor = helper.spawn(EntityTypes.COW, x, 3, z);
        actor.setNoGravity(true);
        actor.setNoAi(true);
        return actor;
    }

    private static final class Session {
        private final GameTestHelper helper;
        private final ServerPlayer player;
        private final Mob target;
        private final Mob immune;
        private final TemporalService service;
        private final TemporalImmunityLease immunity;
        private final Inventory inventory;
        private final ItemStack plain = new ItemStack(Items.APPLE, 3);
        private final ItemStack named = new ItemStack(Items.APPLE, 3);
        private final ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        private final ItemStack main = new ItemStack(Items.CARROT);
        private final ItemStack off = new ItemStack(Items.STICK);
        private @Nullable TemporalImmunityLease gap;
        private int gapTick;
        private @Nullable TemporalTimeline timeline;
        private double speed;

        private Session(GameTestHelper helper) {
            this.helper = helper;
            player = TemporalPlayerTickGameTests.createPlayer(helper, "replay-");
            inventory = player.getInventory();
            target = actor(helper, 4, 2);
            immune = actor(helper, 3, 4);
            service = TemporalApi.get(player);
            immunity = service.acquireTimeStopImmunity(immune);
        }

        private void start() {
            helper.runAtTickTime(39, this::cleanup);
            target.setHealth(8);
            target.setRemainingFireTicks(6);
            target.setAirSupply(189);
            target.setTicksFrozen(7);
            target.addEffect(new MobEffectInstance(MobEffects.SPEED, 80));
            target.addEffect(new MobEffectInstance(MobEffects.SPEED, 4, 1));
            speed = target.getAttributeValue(Attributes.MOVEMENT_SPEED);
            target.setItemSlot(EquipmentSlot.MAINHAND, main);
            target.setItemSlot(EquipmentSlot.OFFHAND, off);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Before"));
            inventory.setItem(9, plain);
            inventory.setItem(10, named);
            player.setItemSlot(EquipmentSlot.HEAD, helmet);
            inventory.setSelectedSlot(2);
            var sphere = TemporalScope.sphere(player.level().dimension(), player.position().add(0, 1, 0), 3.25);
            timeline = service.record(sphere, 16, TemporalTimeline.Profile.WORLD);
            helper.startSequence()
                    .thenExecuteAfter(1, this::changeActors)
                    .thenExecuteAfter(2, this::rewind)
                    .thenExecuteAfter(2, this::verifyActors)
                    .thenExecuteAfter(2, this::rewind)
                    .thenExecuteAfter(2, this::verifyComponents)
                    .thenExecuteAfter(2, this::rewind)
                    .thenExecuteAfter(2, this::verifyCursor)
                    .thenExecuteAfter(2, this::rewind)
                    .thenExecuteAfter(2, this::verifyMotionOnly)
                    .thenExecuteAfter(1, () -> gap = service.acquireTimeStopImmunity(target))
                    .thenExecuteAfter(1, () -> {
                        gapTick = Objects.requireNonNull(timeline).availableTicks();
                        Objects.requireNonNull(gap).close();
                        target.setHealth(3);
                    })
                    .thenExecuteAfter(2, () -> {
                        var active = Objects.requireNonNull(timeline);
                        active.rewind(active.availableTicks() - gapTick, 1);
                    })
                    .thenExecuteAfter(3, () -> {
                        var active = Objects.requireNonNull(timeline);
                        helper.assertTrue(active.mode() == TemporalTimeline.Mode.PAUSED
                                && active.availableTicks() == gapTick, "Missed the immunity boundary");
                        active.resume();
                    })
                    .thenExecuteAfter(1, this::rewind)
                    .thenExecuteAfter(3, this::verifyGap)
                    .thenSucceed();
        }

        private void changeActors() {
            target.setHealth(3);
            target.setRemainingFireTicks(0);
            target.setAirSupply(280);
            target.setTicksFrozen(0);
            target.removeEffect(MobEffects.SPEED);
            target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60));
            target.setItemSlot(EquipmentSlot.MAINHAND, off);
            target.setItemSlot(EquipmentSlot.OFFHAND, main);
            immune.setHealth(2);
            inventory.setItem(9, named);
            inventory.setItem(10, plain);
            player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
            inventory.setItem(11, helmet);
            inventory.setSelectedSlot(5);
        }

        private void rewind() {
            helper.assertTrue(Objects.requireNonNull(timeline).rewind(16, 4) > 0, "Timeline did not record an interval");
        }

        private void verifyActors() {
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.mode() == TemporalTimeline.Mode.PAUSED && active.skippedChanges() == 0,
                    "Clean replay rejected changes: " + active.skippedChanges());
            helper.assertTrue(target.getHealth() == 8 && target.getRemainingFireTicks() == 6
                    && target.getAirSupply() == 189 && target.getTicksFrozen() == 7, "Missing recorded vital state");
            var effect = target.getEffect(MobEffects.SPEED);
            helper.assertTrue(effect != null && effect.getDuration() == 4 && effect.getAmplifier() == 1
                            && !target.hasEffect(MobEffects.GLOWING) && target.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed,
                    "Effect duration, amplifier or attribute was not restored");
            var hidden = Objects.requireNonNull(effect).hiddenEffect;
            helper.assertTrue(hidden != null && hidden.getDuration() == 80, "Lost the previous effect layer");
            helper.assertTrue(target.getMainHandItem() == main && target.getOffhandItem() == off,
                    "Equipment replay did not move the actual hand stacks");
            helper.assertTrue(inventory.getItem(9) == plain && inventory.getItem(10) == named
                    && inventory.getItem(11).isEmpty() && player.getItemBySlot(EquipmentSlot.HEAD) == helmet
                    && inventory.getSelectedSlot() == 2, "Missing player inventory, armor or selection");
            helper.assertTrue(immune.getHealth() == 2, "Time-stop immunity failed for living state");
            active.close();
            timeline = service.record(TemporalScope.entities(Set.of(player.getUUID())), 16, TemporalTimeline.Profile.WORLD);
            inventory.setItem(9, named);
            inventory.setItem(10, plain);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("After"));
            player.setHealth(11);
        }

        private void verifyComponents() {
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.skippedChanges() > 0 && inventory.getItem(9) == named
                            && inventory.getItem(10) == plain && named.getHoverName().getString().equals("After"),
                    "A component conflict did not reject the entire rearrangement");
            helper.assertTrue(player.getHealth() == player.getMaxHealth(), "An inventory conflict blocked health replay");
            active.close();
            timeline = service.record(TemporalScope.entities(Set.of(player.getUUID())), 16, TemporalTimeline.Profile.WORLD);
            inventory.setItem(9, plain);
            inventory.setItem(10, named);
            player.inventoryMenu.setCarried(new ItemStack(Items.PAPER));
        }

        private void verifyCursor() {
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(active.skippedChanges() > 0 && inventory.getItem(9) == plain
                            && inventory.getItem(10) == named && player.inventoryMenu.getCarried().is(Items.PAPER),
                    "Rewound an active cursor transaction");
            player.inventoryMenu.setCarried(ItemStack.EMPTY);
            active.close();
            target.setRemainingFireTicks(0);
            timeline = service.record(TemporalScope.entities(Set.of(target.getUUID())), 16);
            target.setHealth(4);
        }

        private void verifyMotionOnly() {
            var active = Objects.requireNonNull(timeline);
            helper.assertTrue(target.getHealth() == 4 && active.profile() == TemporalTimeline.Profile.MOTION,
                    "Default playback rewrote living state");
            active.close();
            target.setHealth(9);
            timeline = service.record(TemporalScope.entities(Set.of(target.getUUID())), 16, TemporalTimeline.Profile.WORLD);
        }

        private void verifyGap() {
            try {
                helper.assertTrue(Objects.requireNonNull(timeline).availableTicks() == 0 && target.getHealth() == 3,
                        "Resuming at an immunity gap reconnected the pre-immunity state");
                AcademyCraft.LOGGER.info("TEMPORAL_LIVING_REPLAY_GAME_TEST_PASSED");
            } finally {
                cleanup();
            }
        }

        private void cleanup() {
            if (timeline != null) timeline.close();
            if (gap != null) gap.close();
            immunity.close();
            target.discard();
            immune.discard();
            TemporalPlayerTickGameTests.removePlayer(player);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);

        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) {
            super(info);
        }

        @Override
        public void run(GameTestHelper helper) {
            new Session(helper).start();
        }

        @Override
        protected MutableComponent typeDescription() {
            return Component.literal("Temporal state and inventory");
        }

        @Override
        public MapCodec<? extends GameTestInstance> codec() {
            return CODEC;
        }
    }
}
