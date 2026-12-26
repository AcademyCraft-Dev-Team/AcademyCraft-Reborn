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
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;
import org.academy.internal.common.network.ControlTerminalPackets.*;
import org.academy.internal.common.world.item.Items;
import org.academy.internal.server.terminal.ControlTerminal;
import org.jspecify.annotations.NonNull;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class TemporalTerminalGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_terminal");
    private static final String PREFIX = "academy debug tick timeline ";

    private TemporalTerminalGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("time_terminal"), new Instance(new TestData<>(
                environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var player = TemporalPlayerTickGameTests.createPlayer(helper, "rewind-");
        var profile = new NameAndId(player.getGameProfile());
        var service = TemporalApi.get(server);
        var commands = server.getCommands();
        var source = server.createCommandSourceStack().withLevel(level).withPosition(player.position())
                .withPermission(PermissionSet.ALL_PERMISSIONS).withSuppressedOutput();
        var dispatcher = commands.getDispatcher();
        var ids = dispatcher.parse(PREFIX + "id ", source);
        var options = new Options(Scope.SPHERE, TemporalTimeline.Profile.WORLD, 1, 20, 1);
        var record = new RewindRequest(Operation.RECORD, options, null);
        try (var owned = service.record(TemporalScope.sphere(level.dimension(), player.position().add(0, 0, 4), 1), 4)) {
            server.getPlayerList().op(profile, Optional.of(LevelBasedPermissionSet.OWNER), Optional.empty());
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ACADEMY_CONTROL_TERMINAL));
            ControlTerminal.handle(player, record);
            ControlTerminal.handle(player, new Request(Action.CONFIGURE, Mode.REWIND, Ai.STUPOR,
                    10, false, false, "", "", "", 0, 0, 0));
            ControlTerminal.handle(player, new RewindRequest(Operation.RECORD,
                    new Options(Scope.SPHERE, TemporalTimeline.Profile.MOTION, 1, 20, Double.NaN), null));
            helper.assertTrue(dispatcher.getCompletionSuggestions(ids).join().isEmpty(),
                    "Wrong mode or invalid rewind options started a timeline");
            ControlTerminal.handle(player, record);
            var lines = dispatcher.getCompletionSuggestions(ids).join().getList();
            helper.assertTrue(lines.size() == 1, "Terminal recording missing from debug commands");
            var id = UUID.fromString(lines.getFirst().getText());
            ControlTerminal.handle(player, new RewindRequest(Operation.SELECT, options, owned.id()));
            ControlTerminal.handle(player, new RewindRequest(Operation.CLOSE, options, owned.id()));
            helper.assertTrue(owned.mode() == TemporalTimeline.Mode.RECORDING, "Terminal took over an API recording");
            var pause = new RewindRequest(Operation.PAUSE, options, id);
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            ControlTerminal.handle(player, pause);
            var pos = player.blockPosition();
            helper.assertTrue(service.effectiveScale(level, pos, TemporalChannel.BLOCK_ENTITY) == 1,
                    "Missing terminal allowed pause");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.ACADEMY_CONTROL_TERMINAL));
            ControlTerminal.handle(player, pause);
            helper.assertTrue(service.effectiveScale(level, pos, TemporalChannel.BLOCK_ENTITY) == 0,
                    "Terminal pause failed");
            commands.performPrefixedCommand(source, PREFIX + "id " + id + " close");
            commands.performPrefixedCommand(source, PREFIX + "record sphere ~ ~ ~ 1 world");
            ControlTerminal.handle(player, pause);
            var remaining = dispatcher.getCompletionSuggestions(ids).join().getList();
            helper.assertTrue(remaining.size() == 1 && service.effectiveScale(level, pos, TemporalChannel.BLOCK_ENTITY) == 1,
                    "Stale selection fell back to the new recording");
            var other = UUID.fromString(remaining.getFirst().getText());
            ControlTerminal.handle(player, new RewindRequest(Operation.SELECT, options, other));
            ControlTerminal.handle(player, new RewindRequest(Operation.CLOSE, options, other));
            helper.assertTrue(dispatcher.getCompletionSuggestions(ids).join().isEmpty(),
                    "Terminal could not close a command recording");
            helper.succeed();
        } finally {
            for (var line : dispatcher.getCompletionSuggestions(ids).join().getList()) {
                commands.performPrefixedCommand(source, PREFIX + "id " + line.getText() + " close");
            }
            server.getPlayerList().deop(profile);
            TemporalPlayerTickGameTests.removePlayer(player);
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(@NonNull GameTestHelper helper) { verify(helper); }
        @Override public @NonNull MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected @NonNull MutableComponent typeDescription() { return Component.literal("Terminal rewind controls"); }
    }
}
