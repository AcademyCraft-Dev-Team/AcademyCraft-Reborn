package org.academy.internal.common.structure.upgrade.damage;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.academy.api.common.structure.SpaceBlockRef;
import org.academy.api.common.structure.upgrade.StructureDamage;
import org.academy.internal.common.ability.program.ProgramProjection;
import org.academy.internal.common.structure.upgrade.launch.LiveStructureLaunches;
import org.academy.internal.common.util.LevelUtil;
import org.academy.internal.server.ability.AbilityEffectPolicy;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

final class DamageAuthorization {
    static final ScopedValue<Projected> PROJECTION = ScopedValue.newInstance();
    private final StructureDamage.Authority authority;
    private final ServerLevel host;
    private final UUID budgetPrincipal;
    private final @Nullable ProgramProjection projection;
    private DamageAuthorization(StructureDamage.Authority authority, ServerLevel host, UUID budgetPrincipal) {
        this.authority = authority;
        this.host = host;
        this.budgetPrincipal = budgetPrincipal;
        var grant = PROJECTION.isBound() ? PROJECTION.get() : null;
        projection = grant != null && grant.actor() == authority ? grant.handle() : null;
    }

    static @Nullable DamageAuthorization resolve(StructureDamage.Authority authority) {
        if (authority instanceof StructureDamage.ActiveActor(
                var actorContext
        ) && actorContext.actor() instanceof ServerPlayer) {
            return new DamageAuthorization(authority, actorContext.host(), actorContext.actor().getUUID());
        }
        if (authority instanceof StructureDamage.Launched(var launch)) {
            var grant = LiveStructureLaunches.resolve(launch).orElse(null);
            if (grant != null)
                return new DamageAuthorization(authority, launch.host(), grant.ownerId().orElse(grant.actorId()));
        }
        return null;
    }

    ServerLevel host() {
        return host;
    }

    @Nullable Entity actor() {
        if (authority instanceof StructureDamage.ActiveActor(var actorContext)) return actorContext.actor();
        var grant = LiveStructureLaunches.resolve(((StructureDamage.Launched) authority).authority()).orElse(null);
        return grant == null ? null : LiveStructureLaunches.actor(host, grant);
    }

    @Nullable ServerPlayer player() {
        return actor() instanceof ServerPlayer player ? player : null;
    }

    boolean available() {
        if (authority instanceof StructureDamage.Launched(var launch))
            return LiveStructureLaunches.resolve(launch).isPresent();
        var player = player();
        if (player == null || !player.isAlive() || player.isRemoved() || player.hasDisconnected()
                || host.getServer().getLevel(host.dimension()) != host) return false;
        if (projection != null)
            return projection.level() == host && projection.validOrigin(player) && player.mayBuild();
        return player.level() == host && host.getEntity(player.getUUID()) == player;
    }

    boolean allowed() {
        return available() && AbilityEffectPolicy.blockDestruction(host) != AbilityEffectPolicy.Decision.DENY;
    }

    boolean mayBreak(BlockPos world, BlockState block, Optional<SpaceBlockRef> cell) {
        if (!allowed()) return false;
        if (authority instanceof StructureDamage.Launched(var launch))
            return LiveStructureLaunches.mayBreak(launch, world, block, cell);
        var player = player();
        return player != null && (projection == null || ProgramProjection.loadedArea(host, new AABB(world).inflate(1)))
                && host.mayInteract(player, world) && LevelUtil.canAbilityBreak(host, world, block, player)
                && allowed() && host.mayInteract(player, world);
    }

    boolean claim(UUID effect) {
        return !(authority instanceof StructureDamage.Launched(
                var launch
        )) || LiveStructureLaunches.claim(launch, effect);
    }

    boolean same(DamageAuthorization other) {
        if (host != other.host) return false;
        if (authority instanceof StructureDamage.ActiveActor(var actorContext)) {
            return other.authority instanceof StructureDamage.ActiveActor(
                    var otherContext
            ) && actorContext.actor() == otherContext.actor();
        }
        return authority.equals(other.authority);
    }

    BudgetOwner budgetOwner() {

        return new BudgetOwner(host.getServer(), budgetPrincipal);
    }

    record Projected(StructureDamage.ActiveActor actor, ProgramProjection handle) {
    }

    record BudgetOwner(MinecraftServer server, UUID principal) {
    }
}
