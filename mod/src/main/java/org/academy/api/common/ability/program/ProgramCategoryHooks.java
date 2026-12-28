package org.academy.api.common.ability.program;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ProgramCategoryHooks {
    private static final Map<ResourceLocation, Map<String, String>> INPUT_ALIASES = new ConcurrentHashMap<>();
    private static volatile Function<ServerPlayer, @Nullable UUID> attention = unused -> null;
    private static volatile Predicate<Entity> generatedEntity = unused -> false;
    private static volatile Predicate<Block> generatedBlock = unused -> false;

    private ProgramCategoryHooks() {}

    public static void registerInputAliases(ResourceLocation type, Map<String, String> aliases) {
        INPUT_ALIASES.put(type, Map.copyOf(aliases));
    }

    static List<ProgramGraph.Edge> canonicalInputs(List<ProgramGraph.Node> nodes, List<ProgramGraph.Edge> edges) {
        if (INPUT_ALIASES.isEmpty() || edges.isEmpty()) return edges;
        var aliases = new HashMap<Integer, Map<String, String>>();
        for (var node : nodes) {
            var ports = INPUT_ALIASES.get(node.type());
            if (ports != null) aliases.put(node.id(), ports);
        }
        if (aliases.isEmpty()) return edges;
        return edges.stream().map(edge -> {
            var input = edge.to();
            var port = aliases.getOrDefault(input.nodeId(), Map.of()).get(input.port());
            if (port == null) return edge;
            return new ProgramGraph.Edge(edge.from(), new ProgramGraph.Endpoint(input.nodeId(), port));
        }).toList();
    }

    public static void registerAttention(Function<ServerPlayer, @Nullable UUID> provider) {
        attention = provider;
    }

    public static void registerGeneratedTargets(Predicate<Entity> entities, Predicate<Block> blocks) {
        generatedEntity = entities;
        generatedBlock = blocks;
    }

    public static @Nullable UUID attention(ServerPlayer player) {
        return attention.apply(player);
    }

    public static boolean generated(@Nullable Entity entity) {
        return entity != null && generatedEntity.test(entity);
    }

    public static boolean generated(Block block) {
        return generatedBlock.test(block);
    }
}
