package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.client.render.vfx.PlatinumExecutionVfxClient;
import org.academy.internal.client.render.entitycut.EntityCutClient;
import org.academy.internal.client.render.entitycut.FrozenExecutionClient;
import org.academy.internal.common.network.EntityExecutionAckPacket;
import org.academy.internal.common.network.EntityExecutionStatePacket;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.academy.internal.server.entity.EntityExecutionWorldCleanup;
import org.academy.mixin.client.MisakaClientEntityManagerAccess;
import org.academy.mixin.client.MisakaClientLevelStorageAccess;
import org.academy.mixin.common.EntityStateAccessor;
import org.academy.mixin.common.ExecutionEntityLookupAccess;
import org.academy.mixin.common.ExecutionEntitySectionAccess;
import org.academy.mixin.common.ExecutionClassInstancesAccess;
import org.academy.mixin.common.ExecutionEntitySectionsAccess;
import org.academy.mixin.common.ExecutionEntityTickListAccess;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Server packets identify cleanup by dimension and UUID. Numeric IDs alone never select a subject. */
public final class EntityExecutionClient {
    private static final LevelMirror NO_LEVEL = new LevelMirror(null, Map.of());
    private static volatile LevelMirror current = NO_LEVEL;

    private EntityExecutionClient() {
    }

    public static void initialize() {
        EntityExecutionRuntime.installClientTerminalPredicate(entity -> {
            var reference = mirror(Minecraft.getInstance().level).terminal.get(entity.getUUID());
            return reference != null && reference.get() == entity;
        });
    }

    private static LevelMirror mirror(@Nullable ClientLevel level) {
        var observed = current;
        if (observed.level == level) return observed;
        synchronized (EntityExecutionClient.class) {
            if (current.level == level) return current;
            if (Minecraft.getInstance().level != level) return NO_LEVEL;
            current = level == null ? NO_LEVEL : new LevelMirror(level, new ConcurrentHashMap<>());
            return current;
        }
    }

    public static boolean rejectAdmission(Entity entity) {
        var terminal = mirror(Minecraft.getInstance().level).terminal;
        if (entity instanceof Player || !terminal.containsKey(entity.getUUID())) return false;
        terminal.put(entity.getUUID(), new WeakReference<>(entity));
        return true;
    }

    public static void accept(EntityExecutionStatePacket packet) {
        var level = Minecraft.getInstance().level;
        var terminal = mirror(level).terminal;
        if (level == null || !level.dimension().identifier().equals(packet.dimension)) return;
        if (packet.phase == EntityExecutionStatePacket.PREPARING) {
            FrozenExecutionClient.prepare(packet.executionId, packet.targetId, packet.entityId, packet.delayTicks);
        } else if (packet.phase == EntityExecutionStatePacket.CANCELLED) {
            FrozenExecutionClient.stop(packet.executionId);
            PlatinumExecutionVfxClient.stop(packet.executionId);
        } else {
            FrozenExecutionClient.stop(packet.executionId);
            PlatinumExecutionVfxClient.stop(packet.executionId);
            boolean clean;
            try {
                for (var target : findSubjects(level, packet.targetId)) {
                    EntityCutClient.retainBeforeRemoval(target);
                    terminal.put(packet.targetId, new WeakReference<>(target));
                    cleanSubject(level, target);
                }
                terminal.putIfAbsent(packet.targetId, new WeakReference<>(null));
                clean = findSubjects(level, packet.targetId).isEmpty();
            } catch (RuntimeException exception) {
                clean = false;
            }
            MisakaNetworkClient.send(new EntityExecutionAckPacket(packet.executionId, packet.targetId, clean));
        }
    }

    private record LevelMirror(@Nullable ClientLevel level, Map<UUID, WeakReference<@Nullable Entity>> terminal) {}

    private static Set<Entity> findSubjects(ClientLevel level, UUID targetId) {
        var subjects = Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
        Consumer<Entity> collect = entity -> {
            if (!(entity instanceof Player) && entity.getUUID().equals(targetId)) subjects.add(entity);
        };
        var storage = (MisakaClientLevelStorageAccess) level;
        var manager = (MisakaClientEntityManagerAccess) storage.academy$sisterEntityStorage();
        var lookup = (ExecutionEntityLookupAccess) manager.academy$sisterLookup();
        lookup.academy$executionById().values().forEach(collect);
        lookup.academy$executionByUuid().values().forEach(collect);
        var sections = (ExecutionEntitySectionsAccess) manager.academy$sisterSections();
        for (var section : sections.academy$executionSections().values()) {
            var instances = (ExecutionClassInstancesAccess) ((ExecutionEntitySectionAccess) section)
                    .academy$executionStorage();
            instances.academy$executionAllInstances().forEach(collect);
            for (var values : instances.academy$executionByClass().values()) values.forEach(collect);
        }
        var ticks = (ExecutionEntityTickListAccess) storage.academy$sisterTickingEntities();
        ticks.academy$executionActive().values().forEach(collect);
        ticks.academy$executionPassive().values().forEach(collect);
        for (var part : level.dragonParts()) collect.accept(part.getParent());
        return subjects;
    }

    private static void cleanSubject(ClientLevel level, Entity target) {
        var storage = (MisakaClientLevelStorageAccess) level;
        var manager = (MisakaClientEntityManagerAccess) storage.academy$sisterEntityStorage();
        var lookup = (ExecutionEntityLookupAccess) manager.academy$sisterLookup();
        var idOccupant = lookup.academy$executionById().get(target.getId());
        var uuidOccupant = lookup.academy$executionByUuid().get(target.getUUID());
        // A stale object's callback must not remove a new instance which reused its numeric ID.
        if ((idOccupant == null || idOccupant == target) && (uuidOccupant == null || uuidOccupant == target)) {
            try {
                target.remove(Entity.RemovalReason.KILLED);
            } catch (RuntimeException ignored) {
                // The exact-reference fallback still inspects all registered client indexes.
            }
        }
        EntityExecutionWorldCleanup.cleanLookup(manager.academy$sisterLookup(), target);
        EntityExecutionWorldCleanup.cleanSections(manager.academy$sisterSections(), target);
        EntityExecutionWorldCleanup.cleanTickList(storage.academy$sisterTickingEntities(), target);
        level.dragonParts().removeIf(part -> part.getParent() == target);
        ((EntityStateAccessor) target).academy$setRemovalReason(Entity.RemovalReason.KILLED);
    }
}
