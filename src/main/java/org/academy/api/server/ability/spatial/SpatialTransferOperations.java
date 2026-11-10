package org.academy.api.server.ability.spatial;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import org.academy.api.server.ability.AbilityResourceAccount;
import org.academy.internal.common.ability.spatial.SpatialTransferRuntime;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Server-authorized, paid spatial preparation shared by manual skills, programs and autonomous casters. */
public final class SpatialTransferOperations {
    private SpatialTransferOperations() {}

    public enum Kind { ENTITY, BLOCKS }
    public enum Status { LOADING, SELECTING, CHARGING, READY, TRANSFERRED, CANCELLED, FAILED, RECOVERY_REQUIRED }

    public record Request(Kind kind, EntitySpatialTransfers.Address source, EntitySpatialTransfers.Address destination,
                          @Nullable UUID target, List<BlockPos> blocks, Rotation rotation,
                          boolean fetch, boolean trackLocalTarget, boolean followCasterDestination) {
        public Request {
            Objects.requireNonNull(kind);
            Objects.requireNonNull(source);
            Objects.requireNonNull(destination);
            Objects.requireNonNull(rotation);
            blocks = blocks.stream().map(BlockPos::immutable).distinct().toList();
            if (blocks.size() > BlockSpatialTransfers.MAX_CELLS || kind == Kind.BLOCKS && blocks.isEmpty()
                    || kind == Kind.ENTITY && !blocks.isEmpty()) throw new IllegalArgumentException("Invalid spatial selection");
        }
    }

    /** Prices are base skill costs. The trusted caller applies proficiency/configuration modifiers exactly once. */
    @FunctionalInterface public interface Charge {
        AbilityResourceAccount.@Nullable Debit debit(float baseCp, int iterationPoints);
    }

    public record Authority(BooleanSupplier authorized, Charge charge, Predicate<Entity> targets,
                            Predicate<Entity> cooperative, BiPredicate<ServerLevel, BlockPos> blocks,
                            int maximumBlockSpan, Consumer<Handle> changed) {
        public Authority {
            Objects.requireNonNull(authorized);
            Objects.requireNonNull(charge);
            Objects.requireNonNull(targets);
            Objects.requireNonNull(cooperative);
            Objects.requireNonNull(blocks);
            Objects.requireNonNull(changed);
            if (maximumBlockSpan < 1 || maximumBlockSpan > 4) throw new IllegalArgumentException("Block span");
        }
    }

    public record Candidate(UUID id, String name) {}
    public record Quote(float cp, int iterationPoints, int preparationTicks) {}
    public record Preview(EntitySpatialTransfers.Address source, EntitySpatialTransfers.Address destination,
                          @Nullable UUID target, List<Candidate> candidates,
                          List<BlockPos> sourceBlocks, List<BlockPos> destinationBlocks, Quote quote) {
        public Preview {
            candidates = List.copyOf(candidates);
            sourceBlocks = List.copyOf(sourceBlocks);
            destinationBlocks = List.copyOf(destinationBlocks);
        }
    }

    public interface Handle {
        UUID id();
        Status status();
        String detail();
        @Nullable Preview preview();
        int remainingTicks();
        boolean select(UUID target);
        boolean commit();
        void cancel();
    }

    public static Quote quote(Kind kind, int count, boolean crossDimension, boolean hostilePlayer, boolean fetch) {
        if (count < 1 || count > 64) throw new IllegalArgumentException("Transfer count");
        float cp;
        int iterations;
        if (kind == Kind.BLOCKS) {
            cp = crossDimension ? 140 + 8 * count : 80 + 6 * count;
            iterations = crossDimension ? 40 + (count + 3) / 4 : 20 + (count + 7) / 8;
        } else if (hostilePlayer) {
            cp = crossDimension ? 320 : 240;
            iterations = crossDimension ? 100 : 80;
        } else {
            cp = crossDimension ? 160 : 100;
            iterations = crossDimension ? 50 : 30;
        }
        if (fetch) { cp += 40; iterations += 10; }
        int preparationTicks = crossDimension ? 16 : 8;
        if (hostilePlayer) preparationTicks = crossDimension ? 30 : 20;
        return new Quote(cp, iterations, preparationTicks);
    }

    /** A missing result means admission/payment/budget failed before a live operation was created. */
    public static @Nullable Handle prepare(LivingEntity caster, Request request, Authority authority) {
        return SpatialTransferRuntime.prepare(caster, request, authority);
    }

    public static @Nullable Handle current(LivingEntity caster) { return SpatialTransferRuntime.current(caster); }
}
