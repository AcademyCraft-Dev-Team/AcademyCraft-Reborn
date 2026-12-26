package org.academy.internal.server.entity;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.SimulatedLivingDeathEvent;
import org.jspecify.annotations.Nullable;

import java.util.function.BooleanSupplier;

public final class CommittedDeathNotifications {
    private static final Dispatcher DISPATCHER = new Dispatcher();

    private CommittedDeathNotifications() {
    }

    public static void registerEnhancedDispatcher() {
        DISPATCHER.enhanced = true;
    }

    public static void runDeath(LivingEntity target, DamageSource source, Runnable original) {
        if (target.level().isClientSide() || target.dead || target.isRemoved()) {
            original.run();
            return;
        }
        DISPATCHER.run(target, source, original, () -> target.dead, () -> post(target, source));
    }

    public static boolean onLivingDeath(LivingEntity target, DamageSource source, BooleanSupplier original) {
        return DISPATCHER.notifyVanilla(target, source, original);
    }

    public static void post(LivingEntity target, DamageSource source) {
        try {
            NeoForge.EVENT_BUS.post(new SimulatedLivingDeathEvent(target, source));
        } catch (RuntimeException error) {
            AcademyCraft.getLogger().warn("Completed death notification failed for {}", target.getUUID(), error);
        }
    }

    public static boolean stopDispatch(boolean stop, Entity target, DamageSource source) {
        return stop && !DISPATCHER.delivering(target, source);
    }

    public static boolean stopDispatch(boolean stop, Object @Nullable [] arguments) {
        return stop && (arguments == null || arguments.length != 2
                || !DISPATCHER.delivering(arguments[0], arguments[1])
                && !DISPATCHER.delivering(arguments[1], arguments[0]));
    }

    static final class Dispatcher {
        private final ThreadLocal<@Nullable Attempt> active = new ThreadLocal<>();
        volatile boolean enhanced;

        void run(Object target, Object source, Runnable original, BooleanSupplier committed, Runnable notify) {
            var previous = active.get();
            for (var outer = previous; outer != null; outer = outer.previous) {
                if (outer.target == target) return;
            }
            var attempt = new Attempt(target, source, previous);
            active.set(attempt);
            try {
                original.run();
                if (!attempt.notified && committed.getAsBoolean()) {
                    attempt.notified = true;
                    attempt.delivering = enhanced;
                    notify.run();
                }
            } finally {
                if (previous == null) active.remove();
                else active.set(previous);
            }
        }

        boolean notifyVanilla(Object target, Object source, BooleanSupplier original) {
            var attempt = active.get();
            if (attempt == null || attempt.target != target || attempt.source != source) return original.getAsBoolean();
            if (attempt.notified) return true;
            attempt.notified = true;
            return original.getAsBoolean();
        }

        boolean delivering(Object target, Object source) {
            var attempt = active.get();
            return attempt != null && attempt.delivering && attempt.target == target && attempt.source == source;
        }
    }

    private static final class Attempt {
        final Object target;
        final Object source;
        final @Nullable Attempt previous;
        boolean notified;
        boolean delivering;

        Attempt(Object target, Object source, @Nullable Attempt previous) {
            this.target = target;
            this.source = source;
            this.previous = previous;
        }
    }
}
