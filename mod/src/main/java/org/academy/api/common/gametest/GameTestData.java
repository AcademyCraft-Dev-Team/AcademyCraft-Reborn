package org.academy.api.common.gametest;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ExecutionCommandSource;
import net.minecraft.commands.ParseContext;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.network.Connection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * 26.3 added {@code TestData.dimension}; this factory preserves the previous 11-argument call shape
 * used across the mod's game tests (defaulting to the Overworld).
 */
public final class GameTestData {
    private GameTestData() {
    }

    public static EmbeddedChannel connect(Connection connection) {
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        return channel;
    }

    public static boolean forceTickingChunk(ServerLevel level, ChunkPos chunk) {
        boolean added = !level.getForceLoadedChunks().contains(chunk.pack());
        var loading = level.getChunkSource().addTicketAndLoadWithRadius(TicketType.FORCED, chunk, 2);
        level.getServer().managedBlock(loading::isDone);
        loading.join();
        return added;
    }

    public static int execute(String command, CommandSourceStack source) throws CommandSyntaxException {
        var commands = source.getServer().getCommands();
        var parsed = commands.parseBox().parse(command, ParseContext.of(source));
        return parsed.unpack().executeAll(source, ExecutionCommandSource.resultConsumer());
    }

    public static <E> TestData<E> of(
            E environment,
            Identifier structure,
            int maxTicks,
            int setupTicks,
            boolean required,
            Rotation rotation,
            boolean manualOnly,
            int maxAttempts,
            int requiredSuccesses,
            boolean skyAccess,
            int padding
    ) {
        return new TestData<>(
                environment,
                Level.OVERWORLD,
                structure,
                maxTicks,
                setupTicks,
                required,
                rotation,
                manualOnly,
                maxAttempts,
                requiredSuccesses,
                skyAccess,
                padding
        );
    }
}
