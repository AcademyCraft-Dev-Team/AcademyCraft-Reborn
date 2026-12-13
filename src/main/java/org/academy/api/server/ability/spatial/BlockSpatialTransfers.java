package org.academy.api.server.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.academy.api.common.structure.StructureBlockData;
import org.academy.internal.common.ability.spatial.BlockTransferRuntime;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;

/** Bounded, server-owned block migration plans shared by skills, programs and non-player actors. */
public final class BlockSpatialTransfers {
    public static final int MAX_CELLS = 64;
    public static final int MAX_SPAN = 4;

    private BlockSpatialTransfers() {}

    public record Request(ResourceKey<Level> source, List<BlockPos> positions,
                          ResourceKey<Level> destination, BlockPos anchor, Rotation rotation) {
        public Request {
            Objects.requireNonNull(source);
            Objects.requireNonNull(destination);
            Objects.requireNonNull(anchor);
            Objects.requireNonNull(rotation);
            positions = positions.stream().map(BlockPos::immutable).distinct().toList();
            if (positions.isEmpty() || positions.size() > MAX_CELLS) throw new IllegalArgumentException("Block transfer cell budget");
            anchor = anchor.immutable();
        }
    }

    public enum Status { READY, TRANSFERRED, STALE, BLOCKED, DENIED, UNSUPPORTED, UNAVAILABLE, RECOVERY_REQUIRED }

    /** A preview grants no editing authority. Only its server-owned id can be submitted. */
    public record Preview(UUID id, List<BlockPos> sources, List<BlockPos> destinations, int count) {
        public Preview {
            sources = List.copyOf(sources);
            destinations = List.copyOf(destinations);
        }
    }

    public record Result(Status status, @Nullable Preview preview, String detail) {
        public boolean transferred() { return status == Status.TRANSFERRED; }
    }

    public interface Adapter {
        boolean supports(StructureBlockData payload);
        /** Null admits this payload. Implementations must preserve unique inventory ownership. */
        @Nullable String rejection(ServerLevel source, BlockPos position, StructureBlockData payload);
        /** Remaps position-dependent machine data and orientation before any source is removed. */
        StructureBlockData transform(ServerLevel source, BlockPos from, ServerLevel destination,
                                     BlockPos to, Rotation rotation, StructureBlockData payload);
    }

    public static void registerAdapter(Identifier id, Adapter adapter) { BlockTransferRuntime.register(id, adapter); }

    /** Both endpoint regions must be resident. Built-in world restrictions always apply. */
    public static Result prepare(LivingEntity actor, Request request, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.prepare(actor, request, permission);
    }

    /** Translates the selected block and all its associated parts by the same offset in the actor's level. */
    public static Result prepareTranslation(LivingEntity actor, BlockPos source, BlockPos offset,
                                            BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.prepareTranslation(actor, source, offset, permission);
    }

    public static Result commit(LivingEntity actor, UUID plan, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.commit(actor, plan, permission);
    }

    /** Moves the preview endpoint while retaining the exact source identities of the original plan. */
    public static Result relocate(LivingEntity actor, UUID plan, BlockPos anchor, BiPredicate<ServerLevel, BlockPos> permission) {
        return BlockTransferRuntime.relocate(actor, plan, anchor, permission);
    }

    public static void cancel(LivingEntity actor, UUID plan) { BlockTransferRuntime.cancel(actor, plan); }
}
