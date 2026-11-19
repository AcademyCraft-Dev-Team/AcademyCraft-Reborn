package org.academy.internal.server.entity;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.AcademyCraft;
import org.academy.api.server.entity.SimulatedLivingDeathEvent;

/** Limits non-short-circuiting callback dispatch to delivery of a committed death. */
public final class CommittedDeathNotifications {
    private static final ThreadLocal<SimulatedLivingDeathEvent> ACTIVE = new ThreadLocal<>();

    private CommittedDeathNotifications() {
    }

    public static void post(LivingEntity target, DamageSource source) {
        if (!EntityDeathRuntime.isLethal(target)) return;
        var event = new SimulatedLivingDeathEvent(target, source);
        var previous = ACTIVE.get();
        ACTIVE.set(event);
        try {
            NeoForge.EVENT_BUS.post(event);
        } catch (RuntimeException error) {
            AcademyCraft.LOGGER.warn("Completed death notification failed for {}", target.getUUID(), error);
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public static boolean stopDispatch(boolean stop, Entity target, DamageSource source) {
        if (!stop) return false;
        var event = ACTIVE.get();
        return event == null || target != event.getEntity() || source != event.getSource();
    }

    public static boolean stopDispatch(boolean stop, Object[] arguments) {
        if (!stop) return false;
        var event = ACTIVE.get();
        if (event == null || arguments == null || arguments.length != 2) return true;
        var target = event.getEntity();
        var source = event.getSource();
        return !(arguments[0] == target && arguments[1] == source || arguments[1] == target && arguments[0] == source);
    }
}
