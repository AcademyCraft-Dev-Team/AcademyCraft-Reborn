package org.academy.internal.server.ability;

import org.academy.api.server.ability.AcceleratorVisualEffects;
import org.academy.api.server.ability.AcceleratorVisualEffects.*;
import org.academy.api.server.ability.*;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.network.AcceleratorVisualPacket;
import org.academy.internal.common.network.AcceleratorVisualPacket.Kind;
import org.academy.internal.server.ability.AbilityVisualBroadcast;
import org.jspecify.annotations.Nullable;

public final class AcceleratorVisualEffectsBinding implements AcceleratorVisualEffects.Provider {
    private static final Vec3 UP = new Vec3(0, 1, 0);

    public AcceleratorVisualEffectsBinding() {
    }

    @Override
    public void vectorAccelBurst(LivingEntity actor, Vec3 origin, Vec3 direction) {
        emit(actor, null, Kind.VECTOR_ACCEL_BURST, origin, direction, 1.0f, 8);
    }

    @Override
    public void kineticThrowLift(LivingEntity actor, Vec3 bottomCenter, float radius) {
        emit(actor, null, Kind.KINETIC_THROW_LIFT, bottomCenter, UP, radius, 20);
    }

    @Override
    public void abyssSeparateLock(LivingEntity actor, LivingEntity target) {
        separation(actor, target, Kind.ABYSS_SEPARATE_LOCK, 20);
    }

    @Override
    public void abyssSeparateFinish(LivingEntity actor, LivingEntity target) {
        separation(actor, target, Kind.ABYSS_SEPARATE_FINISH, 12);
    }

    private static void separation(LivingEntity actor, LivingEntity target, Kind kind, int durationTicks) {
        var origin = target.getBoundingBox().getCenter();
        var direction = origin.subtract(actor.getBoundingBox().getCenter());
        if (direction.lengthSqr() < 1.0e-8) direction = UP;
        emit(actor, target, kind, origin, direction, target.getBbWidth(), durationTicks);
    }

    private static void emit(LivingEntity actor, @Nullable LivingEntity target, Kind kind,
                             Vec3 origin, Vec3 direction, float scale, int durationTicks) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || target != null && target.level() != level) return;
        AbilityVisualBroadcast.send(level, origin, new AcceleratorVisualPacket(level.dimension().identifier(),
                kind, actor.getId(), target == null ? -1 : target.getId(), origin, direction, scale, durationTicks));
    }
}
