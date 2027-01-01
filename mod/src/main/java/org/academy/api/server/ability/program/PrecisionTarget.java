package org.academy.api.server.ability.program;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademySpatialServices;
import org.jspecify.annotations.Nullable;

import java.util.function.Supplier;

public interface PrecisionTarget {
    static @Nullable PrecisionTarget current(Entity actor) {
        return AcademySpatialServices.target(actor);
    }

    ServerPlayer caster();

    ServerLevel level();

    @Nullable Entity entity();

    Vec3 origin();

    boolean valid();

    boolean permits(Vec3 point);

    <T extends @Nullable Object> T within(Supplier<T> operation);
}
