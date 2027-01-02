package org.academy.api.common.structure.upgrade;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.api.common.structure.StructureRef;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.academy.AcademyCraft.STRUCTURES;

public final class StructureLaunches {
    public static final Identifier PLAYER_PRESENT = Identifier.parse("academy:player_present_v1");
    public static final int MAX_LIFETIME_TICKS = 72_000;

    private StructureLaunches() {
    }

    public static void registerPolicy(MinecraftServer server, Identifier id, int version, Policy policy) {
        STRUCTURES.upgrades().registerPolicy(server, id, version, policy);
    }

    public static StructureOperation.Result<StructureImpactFeed.LaunchAuthority> issue(
            StructureOperation.ActorContext actor, Identifier policy, Optional<UUID> owner,
            int lifetimeTicks, Optional<StructureRef> source) {
        return STRUCTURES.upgrades().issue(actor, policy, owner, lifetimeTicks, source);
    }

    public static boolean revoke(ServerLevel host, UUID launchId) {
        return STRUCTURES.upgrades().revoke(host, launchId);
    }

    public interface Policy {
        boolean mayIssue(StructureOperation.ActorContext actor, Grant proposed);

        boolean mayUse(ServerLevel host, Grant grant, @Nullable Entity currentActor);

        boolean mayBreak(ServerLevel host, Grant grant, @Nullable Entity currentActor, BlockPos world, BlockState state);
    }

    public record Source(StructureRef reference, UUID creationId) {
        public Source {
            Objects.requireNonNull(reference);
            Objects.requireNonNull(creationId);
            reference = new StructureRef(reference.id(), reference.dimension(), reference.backend(), 0);
        }
    }

    public record Grant(UUID id, Identifier dimension, UUID actorId, Identifier actorType,
                        Optional<UUID> ownerId, Identifier policyId, int policyVersion,
                        long createdTick, long expiresTick, Optional<Source> source) {
        public Grant {
            Objects.requireNonNull(id);
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(actorId);
            Objects.requireNonNull(actorType);
            Objects.requireNonNull(ownerId);
            Objects.requireNonNull(policyId);
            Objects.requireNonNull(source);
            if (policyVersion < 1 || createdTick < 0 || expiresTick <= createdTick
                    || expiresTick - createdTick > MAX_LIFETIME_TICKS
                    || source.filter(value -> !value.reference().dimension().equals(dimension)).isPresent()) {
                throw new IllegalArgumentException("Invalid bounded launch grant");
            }
        }
    }
}
