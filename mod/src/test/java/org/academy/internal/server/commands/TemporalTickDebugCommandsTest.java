package org.academy.internal.server.commands;

import com.mojang.brigadier.tree.ArgumentCommandNode;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import org.academy.api.server.time.TemporalChannel;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.internal.server.time.TemporalTickDiagnostics;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalTickDebugCommandsTest {
    @Test
    void tickCommandExposesInspectionAndEveryControlScope() {
        var tick = TemporalTickDebugCommands.register().build();

        assertNotNull(tick.getCommand());
        assertNotNull(tick.getChild("targets"));
        assertNotNull(tick.getChild("inspect"));
        assertNotNull(tick.getChild("list"));
        assertNotNull(tick.getChild("clear"));
        assertNotNull(tick.getChild("help"));
        var add = tick.getChild("field").getChild("add");
        assertNotNull(add.getChild("save"));
        assertNotNull(add.getChild("dimension"));
        assertNotNull(add.getChild("sphere"));
        assertNotNull(add.getChild("entities"));
        assertNotNull(add.getChild("entities")
                .getChild("targets")
                .getChild("scale")
                .getChild("channels"));
        assertNotNull(tick.getChild("immunity").getChild("add"));
        var timeline = tick.getChild("timeline");
        assertNotNull(timeline.getChild("record").getChild("dimension").getCommand());
        assertNotNull(timeline.getChild("record").getChild("dimension").getChild("world").getCommand());
        assertNotNull(timeline.getChild("record").getChild("entity").getChild("target").getCommand());
        assertNotNull(timeline.getChild("record").getChild("sphere").getChild("center").getChild("radius").getCommand());
        assertNotNull(timeline.getChild("record").getChild("entity").getChild("target").getChild("world").getCommand());
        assertNotNull(timeline.getChild("record").getChild("sphere").getChild("center").getChild("radius")
                .getChild("world").getCommand());
        assertNotNull(timeline.getChild("list").getCommand());
        var selected = timeline.getChild("id").getChild("uuid");
        ArgumentCommandNode<?, ?> argument = assertInstanceOf(ArgumentCommandNode.class, selected);
        assertInstanceOf(UuidArgument.class, SerializableArgument.unwrapOrThrow(argument.getType()));
        assertNotNull(argument.getCustomSuggestions());
        for (var controls : List.of(timeline, selected)) {
            assertNotNull(controls.getCommand());
            assertNotNull(controls.getChild("rewind").getChild("ticks").getCommand());
            assertNotNull(controls.getChild("rewind").getChild("ticks").getChild("speed").getCommand());
            for (var name : List.of("pause", "resume", "close", "status")) {
                assertNotNull(controls.getChild(name).getCommand());
            }
        }
    }

    @Test
    void aliasesAndCommaSeparatedControlSetsAreParsed() throws Exception {
        assertEquals(TemporalChannel.worldSimulation(),
                TemporalTickDebugCommands.parseChannels("world"));
        assertEquals(TemporalChannel.worldSimulation(),
                TemporalTickDebugCommands.parseChannels("integrated"));
        assertEquals(Set.of(
                        TemporalChannel.WEATHER_AND_RAID,
                        TemporalChannel.NATURAL_SPAWNING,
                        TemporalChannel.ENTITY,
                        TemporalChannel.BLOCK_ENTITY,
                        TemporalChannel.SCHEDULED_BLOCK,
                        TemporalChannel.SCHEDULED_FLUID,
                        TemporalChannel.RANDOM_TICK,
                        TemporalChannel.BLOCK_EVENT,
                        TemporalChannel.ACADEMY_SCHEDULER
                ),
                TemporalTickDebugCommands.parseChannels("spatial"));
        assertEquals(Set.of(
                        TemporalChannel.ENTITY,
                        TemporalChannel.RANDOM_TICK
                ),
                TemporalTickDebugCommands.parseChannels(
                        "entity,random_tick"
                ));
        assertEquals(Set.of(
                        TemporalPauseSource.ACADEMY_PAUSE,
                        TemporalPauseSource.EXTERNAL_COMPATIBILITY
                ),
                TemporalTickDebugCommands.parseSources(
                        "academy_pause,external_compatibility"
                ));
    }

    @Test
    void reportKeepsEveryTemporalChannelVisible() {
        var channels = Arrays.stream(TemporalChannel.values())
                .map(channel -> new TemporalTickDiagnostics.ChannelState(
                        channel,
                        channel == TemporalChannel.ENTITY,
                        1.0D,
                        channel == TemporalChannel.RANDOM_TICK ? 0.0D : 1.0D,
                        null
                ))
                .toList();
        var snapshot = new TemporalTickDiagnostics(
                Identifier.fromNamespaceAndPath("minecraft", "overworld"),
                BlockPos.ZERO,
                20L,
                20L,
                1L,
                false,
                new TemporalTickDiagnostics.VanillaTickState(
                        20.0F,
                        false,
                        true,
                        false,
                        0,
                        false
                ),
                channels,
                List.of(),
                List.of(),
                new TemporalTickDiagnostics.QueueState(
                        TemporalChannel.SCHEDULED_BLOCK,
                        true,
                        2,
                        0,
                        false,
                        0
                ),
                new TemporalTickDiagnostics.QueueState(
                        TemporalChannel.SCHEDULED_FLUID,
                        true,
                        3,
                        1,
                        false,
                        1
                ),
                new TemporalTickDiagnostics.AccumulatorState(
                        1,
                        2,
                        1,
                        1,
                        1,
                        2,
                        1,
                        3,
                        1,
                        2,
                        1
                ),
                null
        );

        var report = TemporalTickDebugCommands.format(snapshot);

        for (var channel : TemporalChannel.values()) {
            assertTrue(report.contains(channel.name()));
        }
        assertTrue(report.contains("RANDOM_TICK 1.000x/§cPAUSED"));
        assertTrue(report.contains("Queue SCHEDULED_FLUID: pending=3 frozen=1"));
        assertTrue(report.contains("weather=1 raid=1 blockEvent=2"));
        assertTrue(report.contains("serverClock=1 academyScheduler=3"));
        assertTrue(report.contains(
                "worldBorder=1 customSpawner=2 dragonFight=1"
        ));
    }
}
