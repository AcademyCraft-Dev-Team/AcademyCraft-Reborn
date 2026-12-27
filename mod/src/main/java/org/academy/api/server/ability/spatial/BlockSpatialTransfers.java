package org.academy.api.server.ability.spatial;

import org.academy.AcademySpatialServices;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.academy.api.server.ability.spatial.TransferBlockData;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;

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
        boolean supports(TransferBlockData payload);

        @Nullable String rejection(ServerLevel source, BlockPos position, TransferBlockData payload);

        TransferBlockData transform(ServerLevel source, BlockPos from, ServerLevel destination,
                                     BlockPos to, Rotation rotation, TransferBlockData payload);
    }

    public static void registerAdapter(ResourceLocation id, Adapter adapter) {
        AcademySpatialServices.registerAdapter(id, adapter);
    }

    public static Result prepare(LivingEntity actor, Request request, BiPredicate<ServerLevel, BlockPos> permission) {
        return AcademySpatialServices.prepare(actor, request, permission);
    }

    public static Result prepareTranslation(LivingEntity actor, BlockPos source, BlockPos offset,
                                            BiPredicate<ServerLevel, BlockPos> permission) {
        return AcademySpatialServices.prepareTranslation(actor, source, offset, permission);
    }

    public static Result commit(LivingEntity actor, UUID plan, BiPredicate<ServerLevel, BlockPos> permission) {
        return AcademySpatialServices.commit(actor, plan, permission);
    }

    public static Result relocate(LivingEntity actor, UUID plan, BlockPos anchor, BiPredicate<ServerLevel, BlockPos> permission) {
        return AcademySpatialServices.relocate(actor, plan, anchor, permission);
    }

    public static void cancel(LivingEntity actor, UUID plan) {
        AcademySpatialServices.cancel(actor, plan);
    }
}
