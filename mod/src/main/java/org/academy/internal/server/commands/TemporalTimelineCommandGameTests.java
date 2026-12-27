package org.academy.internal.server.commands;

import java.util.Collection;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.gametest.framework.GameTestGenerator;
import org.academy.api.common.gametest.GameTestData;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.server.time.TemporalApi;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalScope;
import org.academy.api.server.time.TemporalTimeline;

@GameTestHolder("academy")
public final class TemporalTimelineCommandGameTests {
    private static final ResourceLocation TYPE = AcademyCraft.academy("temporal_timeline_commands");
    private static final String PREFIX = "academy debug tick timeline ";

    private TemporalTimelineCommandGameTests() {}

    @GameTestGenerator
    public static Collection<TestFunction> gameTests() {
        return GameTestData.suite(TemporalTimelineCommandGameTests::registerTests);
    }

    private static void registerTests(GameTestData.Suite event) {
        var environment = event.registerEnvironment(TYPE);
        event.registerTest(AcademyCraft.academy("time_timeline_commands"), new Instance(GameTestData.of(
                environment, ResourceLocation.withDefaultNamespace("empty"), 40, 0, true,
                Rotation.NONE, false, 1, 1, false, 16)));
    }

    private static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var server = level.getServer();
        var service = TemporalApi.get(server);
        var dispatcher = server.getCommands().getDispatcher();
        var first = helper.absolutePos(new BlockPos(1, 2, 1));
        var second = first.offset(3, 0, 0);
        var source = server.createCommandSourceStack().withLevel(level).withPosition(Vec3.atCenterOf(first))
                .withPermission(4).withSuppressedOutput();
        var ids = dispatcher.parse(PREFIX + "id ", source);
        helper.assertTrue(dispatcher.getCompletionSuggestions(ids).join().isEmpty(), "Expected a clean test dimension");
        try {
            var scope = TemporalScope.sphere(level.dimension(), source.getPosition().add(0, 0, 3), 1);
            try (var owned = service.record(scope, 4)) {
                helper.assertTrue(dispatcher.execute(PREFIX + "record sphere ~ ~ ~ 1 world", source) == 1,
                        "Could not start first debug recording");
                var suggestions = dispatcher.getCompletionSuggestions(ids).join().getList();
                helper.assertTrue(suggestions.size() == 1, "Missing timeline ID or leaked an API-owned ID");
                var selected = PREFIX + "id " + suggestions.getFirst().getText() + " ";
                helper.assertTrue(dispatcher.execute(PREFIX + "record sphere ~3 ~ ~ 1 world", source) == 1
                        && dispatcher.execute(PREFIX + "list", source) == 2, "Debug list has wrong ownership or scope");
                helper.assertTrue(dispatcher.execute(PREFIX + "record dimension", source) == 0,
                        "Overlapping dimension recording was accepted");
                helper.assertTrue(dispatcher.execute(PREFIX + "close", source) == 0
                        && dispatcher.execute(PREFIX + "id " + owned.id() + " close", source) == 0,
                        "An ambiguous or foreign timeline was closed");
                helper.assertTrue(dispatcher.execute(selected + "pause", source) == 1
                        && service.effectiveScale(level, first, TemporalChannel.BLOCK_ENTITY) == 0
                        && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 1,
                        "Selected pause affected the wrong region");
                helper.assertTrue(dispatcher.execute(selected + "close", source) == 1
                        && dispatcher.execute(selected + "close", source) == 0
                        && dispatcher.execute(PREFIX + "close", source) == 1
                        && owned.mode() == TemporalTimeline.Mode.RECORDING, "Invalid ID fell back to another timeline");
            }
            helper.assertTrue(dispatcher.execute(PREFIX + "record dimension world", source) == 1
                    && dispatcher.execute(PREFIX + "pause", source) == 1
                    && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 0
                    && dispatcher.execute(PREFIX + "close", source) == 1
                    && service.effectiveScale(level, second, TemporalChannel.BLOCK_ENTITY) == 1,
                    "Dimension recording or legacy controls failed");
            helper.succeed();
        } catch (CommandSyntaxException exception) {
            throw new AssertionError("Timeline command failed", exception);
        } finally {
            for (var id : dispatcher.getCompletionSuggestions(ids).join().getList()) {
                server.getCommands().performPrefixedCommand(source, PREFIX + "id " + id.getText() + " close");
            }
        }
    }

    private static final class Instance extends GameTestData.Instance {
        private Instance(GameTestData info) { super(info); }
        @Override public void run(GameTestHelper helper) { verify(helper); }
    }
}
