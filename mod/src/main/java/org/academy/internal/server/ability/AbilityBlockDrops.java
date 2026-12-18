package org.academy.internal.server.ability;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.server.storage.SpatialStorageService;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class AbilityBlockDrops {
    private static final ThreadLocal<@Nullable ServerPlayer> BREAKER = new ThreadLocal<>();

    private AbilityBlockDrops() {
    }

    public static @Nullable ServerPlayer currentBreaker() {
        return BREAKER.get();
    }

    public static Scope capture(@Nullable ServerPlayer player) {
        var previous = BREAKER.get();
        if (player != null) BREAKER.set(player);
        return new Scope(previous);
    }

    public static boolean run(ServerPlayer player, BooleanSupplier action) {
        return run(player.level(), player, action);
    }

    public static boolean run(Level level, ServerPlayer player, BooleanSupplier action) {
        if (AbilityEffectPolicy.blockDestruction(level) == AbilityEffectPolicy.Decision.DENY) return false;
        try (var ignored = capture(player)) {
            return action.getAsBoolean();
        }
    }

    public static List<ItemStack> getDrops(ServerPlayer player, BlockState state, ServerLevel level,
                                           BlockPos pos, @Nullable BlockEntity blockEntity,
                                           @Nullable Entity breaker, ItemInstance tool) {
        try (var ignored = capture(player)) {
            return Block.getDrops(state, level, pos, blockEntity, breaker, tool);
        }
    }

    public static boolean destroyBlock(Level level, BlockPos pos, boolean drops, ServerPlayer player) {
        return run(level, player, () -> level.destroyBlock(pos,
                drops || SpatialStorageService.hasEnabledUnit(player), player));
    }

    public static boolean harvestBlock(ServerLevel level, BlockPos pos, ServerPlayer controller,
                                       Entity breaker, ItemInstance tool, Consumer<List<ItemStack>> onDrops) {
        var state = level.getBlockState(pos);
        if (state.isAir()) return false;
        var drops = getDrops(controller, state, level, pos, level.getBlockEntity(pos), breaker, tool);
        if (!run(level, controller, () -> level.destroyBlock(pos, false, breaker))) return false;
        onDrops.accept(drops);
        return true;
    }

    public static final class Scope implements AutoCloseable {
        private final @Nullable ServerPlayer previous;
        private boolean closed;

        private Scope(@Nullable ServerPlayer previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (previous == null) BREAKER.remove();
            else BREAKER.set(previous);
        }
    }

    private static final class MiningTools {
        static final List<Item> ALL = List.of(Items.NETHERITE_AXE, Items.NETHERITE_PICKAXE,
                Items.NETHERITE_SHOVEL, Items.NETHERITE_HOE, Items.NETHERITE_SWORD);
    }

    public static ItemStack miningTool(BlockState state) {
        for (var item : MiningTools.ALL) {
            var tool = item.components().get(DataComponents.TOOL);
            if (tool != null && tool.isCorrectForDrops(state)) return new ItemStack(item);
        }
        return new ItemStack(MiningTools.ALL.getFirst());
    }
}
