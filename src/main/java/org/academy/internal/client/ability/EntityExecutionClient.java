package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.client.render.vfx.PlatinumExecutionVfxClient;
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
import org.misaka.MisakaNetworkClient;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Server packets identify cleanup by dimension and UUID. Numeric IDs alone never select a subject. */
public final class EntityExecutionClient {
    private static final Map<UUID, WeakReference<Entity>> TERMINAL = Collections.synchronizedMap(new HashMap<>());
    private static Object currentLevel;

    private EntityExecutionClient() {
    }

    public static void initialize() {
        EntityExecutionRuntime.installClientTerminalPredicate(entity -> {
            var level = Minecraft.getInstance().level;
            if (level != currentLevel) {
                TERMINAL.clear();
                currentLevel = level;
            }
            var reference = TERMINAL.get(entity.getUUID());
            return reference != null && reference.get() == entity;
        });
    }

    public static boolean rejectAdmission(Entity entity) {
        var level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            TERMINAL.clear();
            currentLevel = level;
        }
        if (entity instanceof Player || !TERMINAL.containsKey(entity.getUUID())) return false;
        TERMINAL.put(entity.getUUID(), new WeakReference<>(entity));
        return true;
    }

    public static void accept(EntityExecutionStatePacket packet) {
        var level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            TERMINAL.clear();
            currentLevel = level;
        }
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
                    org.academy.internal.client.render.entitycut.EntityCutClient.retainBeforeRemoval(target);
                    TERMINAL.put(packet.targetId, new WeakReference<>(target));
                    cleanSubject(level, target);
                }
                TERMINAL.putIfAbsent(packet.targetId, new WeakReference<>(null));
                clean = findSubjects(level, packet.targetId).isEmpty();
            } catch (RuntimeException exception) {
                clean = false;
            }
            MisakaNetworkClient.send(new EntityExecutionAckPacket(packet.executionId, packet.targetId, clean));
        }
    }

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
