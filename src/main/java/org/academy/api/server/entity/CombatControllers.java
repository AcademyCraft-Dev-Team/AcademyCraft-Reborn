package org.academy.api.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.neoforged.neoforge.entity.PartEntity;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/** Resolves a loaded world instance to the living combatant that currently targets the observer. */
public final class CombatControllers {
    public interface Binding {
        @Nullable LivingEntity attacker(Entity instance, LivingEntity observer);
    }

    public record Contact(Entity instance, LivingEntity attacker) {
        public boolean stillTargets(LivingEntity observer) {
            return !instance.isRemoved() && instance.level() == observer.level()
                    && resolve(instance, observer) == attacker;
        }
    }

    private static final ConcurrentHashMap<EntityType<?>, Binding> BINDINGS = new ConcurrentHashMap<>();
    public interface InstanceSource {
        Iterable<? extends Entity> loadedInstances(ServerLevel level);
    }
    private static final CopyOnWriteArrayList<InstanceSource> SOURCES = new CopyOnWriteArrayList<>();
    private CombatControllers() {}

    /** An integration can name a controller only when it has an explicit target equal to the observer. */
    public static void register(EntityType<?> type, Binding binding) {
        if (BINDINGS.putIfAbsent(type, binding) != null) throw new IllegalStateException("Duplicate controller for " + type);
    }

    /** For combat controllers ticked from a mod-owned level collection, outside vanilla's entity lookup. */
    public static AutoCloseable registerSource(InstanceSource source) {
        SOURCES.add(Objects.requireNonNull(source));
        return () -> SOURCES.remove(source);
    }

    public static boolean directlyTargets(LivingEntity attacker, LivingEntity observer) {
        if (attacker instanceof Mob mob && mob.getTarget() == observer) return true;
        var memory = attacker.getBrain().getMemoryInternal(MemoryModuleType.ATTACK_TARGET);
        return memory != null && memory.orElse(null) == observer;
    }

    private static @Nullable LivingEntity resolve(Entity instance, LivingEntity observer) {
        if (instance instanceof PartEntity<?> part) instance = part.getParent();
        var binding = BINDINGS.get(instance.getType());
        if (binding != null) {
            var controller = binding.attacker(instance, observer);
            if (controller != null) return controller;
        }
        if (instance instanceof LivingEntity living && directlyTargets(living, observer)) return living;
        var rider = instance.getControllingPassenger();
        return rider != null && directlyTargets(rider, observer) ? rider : null;
    }

    public static @Nullable Contact nearest(ServerLevel level, LivingEntity observer, double range, Predicate<LivingEntity> permitted) {
        var best = nearestIn(level.getAllEntities(), level, observer, permitted, range * range, null);
        for (var source : SOURCES)
            best = nearestIn(source.loadedInstances(level), level, observer, permitted, range * range, best);
        return best;
    }

    private static @Nullable Contact nearestIn(Iterable<? extends Entity> instances, ServerLevel level, LivingEntity observer,
                                                Predicate<LivingEntity> permitted, double limit, @Nullable Contact best) {
        if (best != null) limit = observer.distanceToSqr(best.attacker);
        for (var instance : instances) {
            if (instance == observer || instance.isRemoved() || instance.level() != level) continue;
            var controller = resolve(instance, observer);
            if (controller == null || controller == observer || controller.level() != level || !controller.isAlive()
                    || controller.isRemoved() || !permitted.test(controller)) continue;
            double distance = observer.distanceToSqr(controller);
            if (distance <= limit) {
                best = new Contact(instance, controller);
                limit = distance;
            }
        }
        return best;
    }
}
