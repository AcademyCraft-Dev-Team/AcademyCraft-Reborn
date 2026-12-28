package org.academy.internal.server.ability.gametest;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.sovereignty.ControlSovereignty;
import org.academy.api.server.ability.AbilitySystemServer;
import org.academy.internal.common.ability.AbilityCategories;
import org.academy.internal.common.ability.Skills;
import org.academy.internal.common.ability.mentalout.skills.lv4.PainSuppression;
import org.academy.internal.common.ability.program.CapturedProgramPlayer;
import org.academy.internal.server.ability.SovereigntyRecheck;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@EventBusSubscriber
public final class ControlSovereigntyGameTests extends GameTestInstance {
    private static final Identifier TYPE = AcademyCraft.academy("control_sovereignty");
    private static final MapCodec<ControlSovereigntyGameTests> CODEC =
            TestData.CODEC.xmap(ControlSovereigntyGameTests::new, ControlSovereigntyGameTests::info);

    private ControlSovereigntyGameTests(TestData<Holder<TestEnvironmentDefinition<?>>> data) {
        super(data);
    }

    @SubscribeEvent
    public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> CODEC);
    }

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(TYPE, new ControlSovereigntyGameTests(new TestData<>(environment,
                Identifier.withDefaultNamespace("empty"), 100, 0, true, Rotation.NONE, false, 1, 1, false, 16)));
    }

    @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
    @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Control sovereignty"); }

    @Override
    public void run(@NonNull GameTestHelper helper) {
        try (var peer = CapturedProgramPlayer.create(helper.getLevel(), UUID.randomUUID(), "sovereignty",
                helper.absoluteVec(new Vec3(3, 3, 3)))) {
            var player = peer.player();
            sovereignty(helper, player);
            var system = AbilitySystemServer.getSystem(player);
            var uuid = player.getUUID();
            system.setPlayerAbilityCategory(uuid, AbilityCategories.MENTALOUT.get());
            system.setPlayerLevel(uuid, 4);
            system.addPlayerSkill(player, Skills.PAIN_SUPPRESSION.get().getKeyString());
            system.setPlayerBaseMaxCP(uuid, 1000);
            system.setPlayerAvailableCP(uuid, 1000);
            PainSuppression.Server.setActive(player, true);
            helper.assertTrue(ControlSovereignty.isSovereign(player), "Pain suppression grants control");
            PainSuppression.Server.setActive(player, false);
            helper.assertTrue(!ControlSovereignty.isSovereign(player), "Disabling releases control");
            PainSuppression.Server.setActive(player, true);
            helper.assertTrue(ControlSovereignty.isSovereign(player), "Reactivation grants control");
            system.setPlayerAbilityCategory(uuid, AbilityCategories.ELECTROMASTER.get());
            PainSuppression.Server.sync(player);
            helper.assertTrue(!ControlSovereignty.isSovereign(player), "Changing category releases control");
        }
        helper.succeed();
    }

    private static void sovereignty(GameTestHelper helper, ServerPlayer player) {
        var stack = new ItemStack(Items.BOW);
        var hand = InteractionHand.MAIN_HAND;
        player.setItemInHand(hand, stack);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW));
        Supplier<InteractionResult> replay = () -> SovereigntyRecheck.use(player, hand, stack);
        helper.assertTrue(SovereigntyRecheck.check(player, () -> InteractionResult.FAIL, replay) == InteractionResult.FAIL
                && !player.isUsingItem(), "Ordinary failure is preserved");
        try (var _ = ControlSovereignty.grant(player, TYPE)) {
            helper.assertTrue(ControlSovereignty.isSovereign(player), "Granted control");
            SovereigntyRecheck.check(player, () -> {
                SovereigntyRecheck.reached();
                return InteractionResult.FAIL;
            }, replay);
            helper.assertTrue(!player.isUsingItem(), "A real refusal must not be retried");
            SovereigntyRecheck.check(player, () -> InteractionResult.FAIL, replay);
            helper.assertTrue(player.isUsingItem(), "An intercepted bow use is recovered");
            player.stopUsingItem();
        }
        helper.assertTrue(!ControlSovereignty.isSovereign(player), "Released control");
    }
}
