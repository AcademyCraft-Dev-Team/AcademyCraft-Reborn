package org.academy.api.server.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.program.CheckedProgramTarget;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

/** A server-checked target, not a substitute caster or a chunk lease. */
public interface PrecisionTarget {
    ServerPlayer caster();
    ServerLevel level();
    @Nullable Entity entity();
    Vec3 origin();
    boolean valid();
    boolean permits(Vec3 point);

    /** Bind only the synchronous native call. Persistent sessions must retain and recheck this target. */
    <T> T within(Supplier<T> operation);

    static @Nullable PrecisionTarget current(Entity actor) {
        return CheckedProgramTarget.current(actor);
    }
}
