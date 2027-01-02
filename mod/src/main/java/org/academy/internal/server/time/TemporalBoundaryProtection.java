package org.academy.internal.server.time;

import net.minecraft.world.entity.Entity;
import org.academy.api.server.time.TemporalPauseSource;
import org.academy.api.server.vanilla.MinecraftServerContext;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

public final class TemporalBoundaryProtection {
    private static volatile boolean boundaryHookActive;

    private TemporalBoundaryProtection() {
    }

    public static void markBoundaryHookActive() {
        boundaryHookActive = true;
    }

    public static boolean useMixinBoundary() {
        return !boundaryHookActive;
    }

    public static boolean isProtected(@Nullable Entity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        var server = entity.level().getServer();
        return server instanceof MinecraftServerContext context && context.hasAcademyCraftServer()
                && context.getAcademyCraftServer().getTemporalService()
                .isImmune(entity, TemporalPauseSource.EXTERNAL_COMPATIBILITY);
    }

    public static @Nullable CallbackInfo protectTickCallback(@Nullable CallbackInfo callback, Entity entity) {
        return protectCallback(callback, isProtected(entity));
    }

    public static @Nullable CallbackInfo protectCallback(@Nullable CallbackInfo callback, boolean protectedBoundary) {
        return protectCallback(callback, protectedBoundary, () -> false);
    }

    public static @Nullable CallbackInfo protectCallback(@Nullable CallbackInfo callback, boolean protectedBoundary,
                                                         BooleanSupplier ownedControl) {
        return protectedBoundary && callback != null && !(callback instanceof UncancelableCallback)
                ? new UncancelableCallback(callback, ownedControl) : callback;
    }

    private static final class UncancelableCallback extends CallbackInfo {
        private final CallbackInfo original;
        private final BooleanSupplier ownedControl;

        private UncancelableCallback(CallbackInfo original, BooleanSupplier ownedControl) {
            super(original.getId(), true);
            this.original = original;
            this.ownedControl = ownedControl;
        }

        @Override
        public void cancel() {
            if (ownedControl.getAsBoolean()) {
                original.cancel();
                super.cancel();
            }
        }
    }
}
