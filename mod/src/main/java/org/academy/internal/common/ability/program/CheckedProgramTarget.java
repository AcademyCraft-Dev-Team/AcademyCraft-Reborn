package org.academy.internal.common.ability.program;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.ability.program.ProgramFactor;
import org.academy.api.server.ability.program.PrecisionTarget;
import org.academy.api.server.ability.program.ProgramSpacePolicy;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

public final class CheckedProgramTarget implements PrecisionTarget {
    private static final ScopedValue<CheckedProgramTarget> ACTIVE = ScopedValue.newInstance();
    private final ServerPlayer player;
    private final ServerLevel home;
    private final ServerLevel level;
    private final Vec3 origin;
    private final @Nullable Entity entity;
    private final @Nullable ProgramProjection projection;
    private final boolean query;

    private CheckedProgramTarget(ServerPlayer player, Vec3 origin, @Nullable Entity entity,
                                 @Nullable ProgramProjection projection, boolean query) {
        this.player = player;
        home = player.level();
        level = projection == null ? home : projection.level();
        this.origin = origin;
        this.entity = entity;
        this.projection = projection;
        this.query = query;
    }

    public static @Nullable CheckedProgramTarget resolve(ProgramVmContext vm, ServerPlayer player, ProgramFactor factor, boolean query) {
        ProgramProjection projection = null;
        Entity entity = null;
        Vec3 point;
        if (factor instanceof ProgramFactor.Projection handle) {
            projection = ProgramProjection.handles(vm).find(handle);
            if (projection == null || !projection.available(player, false)) return null;
            if (handle.entity().isPresent()) entity = projection.requireEntity(player);
            point = projection.origin();
        } else if (factor instanceof ProgramFactor.Vector(var vector)) {
            var address = vector.position(player.level().dimension().identifier());
            point = new Vec3(vector.x(), vector.y(), vector.z());
            if (!address.dimension().equals(player.level().dimension().identifier()) || !local(player, point, query)) {
                projection = ProgramProjection.at(player, address);
                if (projection == null) return null;
            }
        } else if (factor instanceof ProgramFactor.Entity(var entityId)) {
            entity = player.level().getEntity(entityId);
            if (entity == null) return null;
            point = entity.position();
            if (!local(player, point, query)) {
                projection = ProgramProjection.targetAny(player, player.level(), point, entity);
                if (projection == null) return null;
            }
        } else return null;
        var result = new CheckedProgramTarget(player, point, entity, projection, query);
        return result.valid() ? result : null;
    }

    public static PrecisionTarget projected(ServerPlayer player, ProgramProjection projection) {
        return new CheckedProgramTarget(player, projection.origin(), projection.requireEntity(player), projection, false);
    }

    public static @Nullable PrecisionTarget guardShot(PrecisionTarget guard, Projectile shot) {
        if (!guard.valid()) return null;
        var entity = guard.entity();
        if (entity == null) return null;
        var level = guard.level();
        if (level != shot.level()) return null;
        var caster = guard.caster();
        var projection = ProgramProjection.targetAny(caster, level, entity.position(), shot);
        return projection == null ? null : projected(caster, projection);
    }

    private static boolean local(ServerPlayer player, Vec3 point, boolean query) {
        return ProgramReach.action(player).contains(point) && (!query || ProgramReach.query(player).contains(point));
    }

    public static @Nullable PrecisionTarget current(Entity actor) {
        var target = ACTIVE.isBound() ? ACTIVE.get() : null;
        return target != null && target.player == actor ? target : null;
    }

    @Override
    public ServerPlayer caster() {
        return player;
    }

    @Override
    public ServerLevel level() {
        return level;
    }

    @Override
    public @Nullable Entity entity() {
        return entity;
    }

    @Override
    public Vec3 origin() {
        return origin;
    }

    @Override
    public boolean valid() {
        if (player.level() != home || !player.isAlive() || player.hasDisconnected() || player.isSpectator())
            return false;
        if (projection != null && !projection.available(player, false)) return false;
        return entity == null ? allowed(origin) : entity.level() == level && entity.isAlive() && !entity.isRemoved()
                && !entity.isSpectator() && level.getEntity(entity.getUUID()) == entity && allowed(entity.position());
    }

    private boolean allowed(Vec3 point) {
        var pos = BlockPos.containing(point);
        return Double.isFinite(point.lengthSqr()) && ProgramProjection.loaded(level, pos) != null
                && level.mayInteract(player, pos)
                && (level == home && local(player, point, query) || ProgramSpacePolicy.canProject(player));
    }

    @Override
    public boolean permits(Vec3 point) {
        return valid() && allowed(point);
    }

    @Override
    public <T extends @Nullable Object> T within(Supplier<T> operation) {
        if (!valid()) throw ProgramProjection.unavailable();
        return ScopedValue.where(ACTIVE, this).call(operation::get);
    }
}
