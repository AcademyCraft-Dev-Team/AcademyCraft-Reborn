package org.academy.internal.client.animation;

import net.minecraft.world.entity.LivingEntity;
import org.jspecify.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

public final class ViltrumiteFlightCompat {
    private static final @Nullable MethodHandle FLIGHT_STATE = resolveFlightState();

    private ViltrumiteFlightCompat() {
    }

    private static @Nullable MethodHandle resolveFlightState() {
        try {
            var player = Class.forName("dev.baranhan.viltrumiteflight.util.ViltrumiteFlightPlayer");
            return MethodHandles.publicLookup().unreflect(player.getMethod("getFlightState"));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    public static boolean isIdle(LivingEntity entity) {
        if (FLIGHT_STATE == null || !FLIGHT_STATE.type().parameterType(0).isInstance(entity)) return false;
        try {
            return FLIGHT_STATE.invoke(entity) instanceof Enum<?> state && state.name().equals("NONE");
        } catch (Throwable ignored) {
            return false;
        }
    }
}
