package org.academy.api.server.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ProgramBlockProperties {
    private static final List<ExplosionResistanceResolver> EXPLOSION_RESISTANCE_RESOLVERS = new CopyOnWriteArrayList<>();

    private ProgramBlockProperties() {
    }

    @FunctionalInterface
    public interface ExplosionResistanceResolver {
        @Nullable Float resolve(ServerLevel level, BlockPos pos, BlockState state);
    }

    public static void registerExplosionResistance(ExplosionResistanceResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        if (!EXPLOSION_RESISTANCE_RESOLVERS.contains(resolver)) {
            EXPLOSION_RESISTANCE_RESOLVERS.add(resolver);
        }
    }

    public static float explosionResistance(ServerLevel level, BlockPos pos, BlockState state) {
        for (var resolver : EXPLOSION_RESISTANCE_RESOLVERS) {
            var resolved = resolver.resolve(level, pos, state);
            if (resolved != null && Float.isFinite(resolved)) {
                return resolved;
            }
        }
        return state.getBlock().getExplosionResistance();
    }
}
