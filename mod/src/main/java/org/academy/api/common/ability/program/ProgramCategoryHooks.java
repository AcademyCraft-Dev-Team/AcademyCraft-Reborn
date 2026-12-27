package org.academy.api.common.ability.program;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import org.jspecify.annotations.Nullable;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ProgramCategoryHooks {
    private static volatile Function<ServerPlayer, @Nullable UUID> attention = unused -> null;
    private static volatile Predicate<Entity> generatedEntity = unused -> false;
    private static volatile Predicate<Block> generatedBlock = unused -> false;

    private ProgramCategoryHooks() {}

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
