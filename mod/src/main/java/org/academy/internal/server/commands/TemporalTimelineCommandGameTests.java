package org.academy.internal.server.commands;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.MapCodec;
import net.minecraft.commands.ServerPlayerSuggestionContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInstance;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.academy.AcademyCraft;
import org.academy.api.common.gametest.GameTestData;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;

import java.util.List;
import java.util.Objects;

@EventBusSubscriber
public final class TemporalTimelineCommandGameTests {
    private static final Identifier TYPE = AcademyCraft.academy("temporal_timeline_commands");
    private static final String PREFIX = "academy debug tick timeline ";

    private TemporalTimelineCommandGameTests() {}

    @SubscribeEvent public static void registerType(RegisterEvent event) {
        event.register(Registries.TEST_INSTANCE_TYPE, TYPE, () -> Instance.CODEC);
    }

    @SubscribeEvent public static void registerTests(RegisterGameTestsEvent event) {
        var environment = event.registerEnvironment(TYPE, new TestEnvironmentDefinition.AllOf(List.of()));
        event.registerTest(AcademyCraft.academy("time_timeline_commands"), new Instance(GameTestData.of(
                environment, Identifier.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var service = TemporalApi.get(server);
        var first = helper.absolutePos(new BlockPos(1, 2, 1));
        var second = first.offset(3, 0, 0);
        var source = Objects.requireNonNull(server.createCommandSourceStack()).withLevel(level).withPosition(Vec3.atCenterOf(first))
                .withPermission(PermissionSet.ALL_PERMISSIONS).withSuppressedOutput();
        var context = new ServerPlayerSuggestionContext(FakePlayerFactory.getMinecraft(level)) {
            @Override
            public PermissionSet permissions() {
                return source.permissions();
            }
        };
        var ids = server.getCommands().suggestionBox().parse(PREFIX + "id ", context);
        helper.assertTrue(ids.computeSuggestions().join().isEmpty(), "Expected a clean test dimension");
        try {
            var scope = TemporalScope.sphere(level.dimension(), source.getPosition().add(0, 0, 3), 1);
            try (var owned = service.record(scope, 4)) {
                helper.assertTrue(GameTestData.execute(PREFIX + "record sphere ~ ~ ~ 1 world", source) == 1,
                        "Could not start first debug recording");
                var suggestions = ids.computeSuggestions().join().getList();
                helper.assertTrue(suggestions.size() == 1, "Missing timeline ID or leaked an API-owned ID");
                var selected = PREFIX + "id " + suggestions.getFirst().getText() + " ";
                helper.assertTrue(GameTestData.execute(PREFIX + "record sphere ~3 ~ ~ 1 world", source) == 1
                        && GameTestData.execute(PREFIX + "list", source) == 2, "Debug list has wrong ownership or scope");
                helper.assertTrue(GameTestData.execute(PREFIX + "record dimension", source) == 0,
                        "Overlapping dimension recording was accepted");
                helper.assertTrue(GameTestData.execute(PREFIX + "close", source) == 0
                        && GameTestData.execute(PREFIX + "id " + owned.id() + " close", source) == 0,
                        "An ambiguous or foreign timeline was closed");
                helper.assertTrue(GameTestData.execute(selected + "pause", source) == 1
                        && service.effectiveScale(level, first, TemporalChannel.BLOCK_ENTITY) == 0
                        && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 1,
                        "Selected pause affected the wrong region");
                helper.assertTrue(GameTestData.execute(selected + "close", source) == 1
                        && GameTestData.execute(selected + "close", source) == 0
                        && GameTestData.execute(PREFIX + "close", source) == 1
                        && owned.mode() == TemporalTimeline.Mode.RECORDING, "Invalid ID fell back to another timeline");
            }
            helper.assertTrue(GameTestData.execute(PREFIX + "record dimension world", source) == 1
                    && GameTestData.execute(PREFIX + "pause", source) == 1
                    && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 0
                    && GameTestData.execute(PREFIX + "close", source) == 1
                    && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 1,
                    "Dimension recording or legacy controls failed");
            helper.succeed();
        } catch (CommandSyntaxException exception) {
            throw new AssertionError("Timeline command failed", exception);
        } finally {
            for (var id : ids.computeSuggestions().join().getList()) {
                server.getCommands().performPrefixedCommand(source, PREFIX + "id " + id.getText() + " close");
            }
        }
    }

    private static final class Instance extends GameTestInstance {
        private static final MapCodec<Instance> CODEC = TestData.CODEC.xmap(Instance::new, Instance::info);
        private Instance(TestData<Holder<TestEnvironmentDefinition<?>>> info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
        @Override public MapCodec<? extends GameTestInstance> codec() { return CODEC; }
        @Override protected MutableComponent typeDescription() { return Component.literal("Timeline debug controls"); }
    }
}
