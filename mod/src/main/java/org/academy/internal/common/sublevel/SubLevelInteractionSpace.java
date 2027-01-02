package org.academy.internal.common.sublevel;

import org.academy.api.common.util.ScopedBinding;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePose;
import org.jspecify.annotations.Nullable;
import java.util.function.Supplier;

public abstract class SubLevelInteractionSpace {
    private static final ScopedBinding<SubLevelInteractionSpace> ACTIVE = ScopedBinding.newInstance();

    protected final Player player;
    protected final Level level;
    protected final StructurePose pose;
    protected final BlockPos origin;
    private final float yaw;
    private final float pitch;

    protected SubLevelInteractionSpace(Player player, Level level, StructurePose pose, BlockPos origin) {
        this.player = player;
        this.level = level;
        this.pose = pose;
        this.origin = origin;
        var look = pose.worldToLocalDirection(player.getLookAngle());
        yaw = localYaw(look, pose.worldToLocalDirection(Vec3.directionFromRotation(0, player.getYRot())));
        pitch = (float) Math.toDegrees(Math.atan2(-look.y, look.horizontalDistance()));
    }

    static float localYaw(Vec3 look, Vec3 horizontal) {
        var direction = look.horizontalDistanceSqr() < 1.0e-12 ? horizontal : look;
        return direction.horizontalDistanceSqr() < 1.0e-12 ? 0 : (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }

    public static @Nullable SubLevelInteractionSpace current() {
        return ACTIVE.isBound() ? ACTIVE.get() : null;
    }

    public static Level levelFor(Player actor, Level original) {
        var space = current();
        return space != null && actor == space.player ? space.level : original;
    }

    public static float yaw(Entity actor, float original) {
        var space = current();
        return space != null && actor == space.player ? space.yaw : original;
    }

    public static float pitch(Entity actor, float original) {
        var space = current();
        return space != null && actor == space.player ? space.pitch : original;
    }

    public final <T> T call(Supplier<T> operation) {
        return ScopedBinding.where(ACTIVE, this).call(operation::get);
    }

    public final boolean owns(Level candidate) {
        return candidate == level;
    }

    public final Vec3 world(Vec3 point) {
        return pose.localToWorldPoint(point.subtract(Vec3.atLowerCornerOf(origin)));
    }

    public final Vec3 direction(Vec3 vector) {
        return pose.localToWorldDirection(vector);
    }
}
