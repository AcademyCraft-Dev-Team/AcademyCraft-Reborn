package org.academy.api.server.ability;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

public interface WorldActions {
    @Nullable ServerPlayer lootPlayer();

    boolean withBlockDrops(ServerPlayer player, BooleanSupplier action);

    boolean harvestBlock(ServerLevel level, BlockPos pos, ServerPlayer controller, Entity breaker, ItemInstance tool, Consumer<List<ItemStack>> onDrops);

    void blockChanged(LevelChunk chunk, BlockPos pos, BlockState after);

    boolean storageEnabled(ItemStack stack);

    List<ItemStack> carriedUnits(ServerPlayer player);

    boolean collect(ServerPlayer player, ItemStack drop);

    boolean consumeStoredItem(MinecraftServer server, ItemStack unit, Predicate<ItemStack> filter);
}
