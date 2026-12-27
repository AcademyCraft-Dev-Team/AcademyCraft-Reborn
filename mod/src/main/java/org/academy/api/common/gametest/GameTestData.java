package org.academy.api.common.gametest;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public record GameTestData(Environment environment, ResourceLocation structure, int maxTicks, int setupTicks,
                           boolean required, Rotation rotation, boolean manualOnly, int maxAttempts,
                           int requiredSuccesses, boolean skyAccess, int padding) {
    public static EmbeddedChannel connect(Connection connection) {
        var channel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        return channel;
    }

    public static boolean forceTickingChunk(ServerLevel level, ChunkPos chunk) {
        boolean added = level.setChunkForced(chunk.x, chunk.z, true);
        try {
            if (!level.isPositionEntityTicking(chunk.getWorldPosition())) {
                ChunkPos.rangeClosed(chunk, 2).forEach(pos -> level.getChunk(pos.x, pos.z));
            }
            return added;
        } catch (RuntimeException | Error failure) {
            if (added) level.setChunkForced(chunk.x, chunk.z, false);
            throw failure;
        }
    }

    public static GameTestData of(Environment environment, ResourceLocation structure, int maxTicks, int setupTicks,
                                  boolean required, Rotation rotation, boolean manualOnly, int maxAttempts,
                                  int requiredSuccesses, boolean skyAccess, int padding) {
        return new GameTestData(environment, structure, maxTicks, setupTicks, required, rotation, manualOnly,
                maxAttempts, requiredSuccesses, skyAccess, padding);
    }

    public static int padding(GameTestInfo test) {
        return test.getTestFunction().function() instanceof Instance instance ? instance.data.padding : 0;
    }

    public static Collection<TestFunction> suite(Consumer<Suite> registration) {
        var suite = new Suite();
        registration.accept(suite);
        return List.copyOf(suite.tests);
    }

    public record Environment(ResourceLocation id, Optional<Difficulty> difficulty) {
    }

    public abstract static class Instance implements Consumer<GameTestHelper> {
        private final GameTestData data;

        protected Instance(GameTestData data) {
            this.data = data;
        }

        @Override
        public final void accept(GameTestHelper helper) {
            var server = helper.getLevel().getServer();
            if (server instanceof GameTestServer) server.setPvpAllowed(true);
            data.environment.difficulty.ifPresent(difficulty -> server.setDifficulty(difficulty, true));
            run(helper);
        }

        public abstract void run(GameTestHelper helper);
    }

    public static final class Suite {
        private final List<TestFunction> tests = new ArrayList<>();

        public Environment registerEnvironment(ResourceLocation id) {
            return new Environment(id, Optional.empty());
        }

        public Environment registerEnvironment(ResourceLocation id, Optional<Difficulty> difficulty) {
            return new Environment(id, difficulty);
        }

        public void registerTest(ResourceLocation id, Instance instance) {
            String selector = System.getProperty("academy.gameTests", "");
            if (!selector.isBlank() && !selector.equals("*") && !selector.equals(id.toString())
                    && !selector.equals(id.getPath()) && !selector.equals(id.getNamespace() + ":*")) return;

            var data = instance.data;
            var structure = data.structure.equals(ResourceLocation.withDefaultNamespace("empty"))
                    ? "academy:empty" : data.structure.toString();
            tests.add(new TestFunction(data.environment.id.toString(), id.toString(), structure, data.rotation,
                    data.maxTicks, data.setupTicks, data.required, data.manualOnly, data.maxAttempts,
                    data.requiredSuccesses, data.skyAccess, instance));
        }
    }
}
