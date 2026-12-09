package org.academy.api.server.ability.teleport;

import net.minecraft.commands.execution.ExecutionContext;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import org.academy.AcademyCraft;

import java.util.Map;
import java.util.WeakHashMap;

/** Temporary teleport denial shared by ability actions and vanilla teleport entry points. */
@EventBusSubscriber(modid = AcademyCraft.MOD_ID)
public final class SpatialInterference {
    private static final Map<Entity, Expiry> EXPIRATIONS = new WeakHashMap<>();
    private static final StackWalker STACK = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private SpatialInterference() {}

    public static Runnable suppress(Entity target, int ticks) {
        if (target.level().isClientSide() || ticks <= 0) return () -> {};
        var previous = EXPIRATIONS.get(target);
        var until = target.level().getGameTime() + ticks;
        var applied = new Expiry(previous == null ? until : Math.max(until, previous.tick()));
        EXPIRATIONS.put(target, applied);
        return () -> {
            if (EXPIRATIONS.get(target) != applied) return;
            if (previous == null) EXPIRATIONS.remove(target);
            else EXPIRATIONS.put(target, previous);
        };
    }

    public static boolean blocksTeleport(Entity entity) {
        if (entity == null || entity.level().isClientSide()) return false;
        var expires = EXPIRATIONS.get(entity);
        if (expires == null) return false;
        if (expires.tick() <= entity.level().getGameTime()) {
            EXPIRATIONS.remove(entity);
            return false;
        }
        return !STACK.walk(frames -> frames.anyMatch(frame -> frame.getDeclaringClass() == ExecutionContext.class
                && frame.getMethodName().equals("runCommandQueue")));
    }

    @SubscribeEvent
    public static void onTeleport(EntityTeleportEvent event) {
        if (blocksTeleport(event.getEntity())) event.setCanceled(true);
    }

    private record Expiry(long tick) {}
}
