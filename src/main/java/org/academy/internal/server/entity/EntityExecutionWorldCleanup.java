package org.academy.internal.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.phys.AABB;
import org.academy.internal.common.world.entity.misaka.protection.MisakaTrackedEntityState;
import org.academy.mixin.common.*;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Standard removal is attempted first. Fallback edits only entries still pointing at the subject. */
public final class EntityExecutionWorldCleanup {
    private EntityExecutionWorldCleanup() {
    }

    public record IndexedTarget(Entity entity, UUID indexedId) {}

    /** Reads raw loaded indexes without visibility, pickability or alive checks. */
    public static List<IndexedTarget> scanLoadedBoxes(ServerLevel level, @Nullable AABB bounds) {
        var manager = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
        var sections = ((PersistentEntitySectionManagerAccessor<?>) manager).academy$getSectionStorage();
        var matches = new IdentityHashMap<Entity, UUID>();
        for (var section : ((ExecutionEntitySectionsAccess) sections).academy$executionSections().values()) {
            var instances = (ExecutionClassInstancesAccess) ((ExecutionEntitySectionAccess) section)
                    .academy$executionStorage();
            scanBoxes(matches, bounds, instances.academy$executionAllInstances());
            for (var typed : instances.academy$executionByClass().values()) scanBoxes(matches, bounds, typed);
        }

        var lookup = (ExecutionEntityLookupAccess) ((ExecutionPersistentManagerAccess) manager).academy$executionLookup();
        scanBoxes(matches, bounds, lookup.academy$executionById().values());
        lookup.academy$executionByUuid().forEach((id, entity) -> {
            if (intersects(entity, bounds)) matches.put(entity, id);
        });
        var ticks = (ExecutionEntityTickListAccess) ((MisakaServerLevelStateAccess) level).academy$getLifecycleTickList();
        scanBoxes(matches, bounds, ticks.academy$executionActive().values());
        var iterated = ticks.academy$executionIterated();
        if (iterated != null && iterated != ticks.academy$executionActive()) {
            scanBoxes(matches, bounds, iterated.values());
        }
        var tracked = ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities();
        for (var entry : tracked.values()) {
            if (entry instanceof MisakaTrackedEntityState state) {
                var entity = state.academy$trackedEntity();
                if (intersects(entity, bounds)) matches.putIfAbsent(entity, entity.getUUID());
            }
        }
        scanBoxes(matches, bounds, ((ExecutionServerLevelAccess) level).academy$executionNavigatingMobs());
        return matches.entrySet().stream().map(entry -> new IndexedTarget(entry.getKey(), entry.getValue())).toList();
    }

    private static void scanBoxes(Map<Entity, UUID> matches, @Nullable AABB bounds, Iterable<? extends Entity> entities) {
        for (var entity : entities) {
            if (!matches.containsKey(entity) && intersects(entity, bounds)) matches.put(entity, entity.getUUID());
        }
    }

    private static boolean intersects(Entity entity, @Nullable AABB bounds) {
        return bounds == null || bounds.intersects(entity.getBoundingBox());
    }

    public static boolean clean(ServerLevel level, Entity target) {
        return clean(level, target, target.getUUID());
    }

    public static boolean clean(ServerLevel level, Entity target, UUID authorizedId) {
        removeReferences(level, target, authorizedId);
        return !residualIndexes(level, target, authorizedId).isEmpty();
    }

    static void removeReferences(ServerLevel level, Entity target, UUID authorizedId) {
        var manager = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
        var access = (ExecutionPersistentManagerAccess) manager;
        var lookup = (ExecutionEntityLookupAccess) access.academy$executionLookup();
        var knownIdentities = new HashSet<UUID>();
        knownIdentities.add(authorizedId);
        knownIdentities.add(target.getUUID());
        for (var entry : lookup.academy$executionByUuid().entrySet()) {
            if (entry.getValue() == target) knownIdentities.add(entry.getKey());
        }
        // A custom die() may change the object's ID while its registered entry retains the old key.
        // Restore the identity of the exact indexed instance before invoking vanilla callbacks.
        for (var entry : lookup.academy$executionById().int2ObjectEntrySet()) {
            if (entry.getValue() == target) {
                target.setId(entry.getIntKey());
                break;
            }
        }
        for (var entry : lookup.academy$executionByUuid().entrySet()) {
            if (entry.getValue() == target) {
                target.setUUID(entry.getKey());
                break;
            }
        }
        try {
            target.remove(Entity.RemovalReason.KILLED);
        } catch (RuntimeException ignored) {
            // Continue with the instance-bound fallback when an override rejects removal.
        }
        try {
            target.setRemoved(Entity.RemovalReason.KILLED);
        } catch (RuntimeException ignored) {
            // A foreign lifecycle callback must not prevent inspecting the remaining indexes.
        }
        var sections = ((PersistentEntitySectionManagerAccessor<?>) manager).academy$getSectionStorage();
        cleanLookup(access.academy$executionLookup(), target);
        cleanSections(sections, target);
        for (var identity : knownIdentities) {
            if (lookup.academy$executionByUuid().get(identity) == null) {
                access.academy$executionKnownUuids().remove(identity);
            }
        }
        cleanTickList(((MisakaServerLevelStateAccess) level).academy$getLifecycleTickList(), target);
        ((ExecutionServerLevelAccess) level).academy$executionNavigatingMobs().removeIf(value -> value == target);
        var tracked = ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities();
        for (var entry : new ArrayList<>(tracked.int2ObjectEntrySet())) {
            if (!(entry.getValue() instanceof MisakaTrackedEntityState state)
                    || state.academy$trackedEntity() != target) continue;
            for (var connection : List.copyOf(state.academy$seenBy())) {
                state.academy$serverEntity().removePairing(connection.getPlayer());
            }
            state.academy$seenBy().clear();
            if (tracked.get(entry.getIntKey()) == entry.getValue()) tracked.remove(entry.getIntKey());
        }
        ((EntityStateAccessor) target).academy$setRemovalReason(Entity.RemovalReason.KILLED);
        level.dragonParts().removeIf(part -> part.getParent() == target);
        target.stopRiding();
        target.ejectPassengers();
    }

    public static boolean remains(ServerLevel level, Entity target) {
        return !residualIndexes(level, target).isEmpty();
    }

    public static List<String> residualIndexes(ServerLevel level, Entity target) {
        return residualIndexes(level, target, target.getUUID());
    }

    public static List<String> residualIndexes(ServerLevel level, Entity target, UUID authorizedId) {
        var remaining = new ArrayList<String>();
        var manager = ((ServerLevelEntityManagerAccessor) level).academy$getEntityManager();
        var access = (ExecutionPersistentManagerAccess) manager;
        var lookup = (ExecutionEntityLookupAccess) access.academy$executionLookup();
        var tracked = ((MisakaChunkMapAccess) level.getChunkSource().chunkMap).academy$getTrackedEntities();
        if (lookup.academy$executionById().values().stream().anyMatch(value -> value == target)) {
            remaining.add("lookup.by_id");
        }
        if (lookup.academy$executionByUuid().values().stream().anyMatch(value -> value == target)) {
            remaining.add("lookup.by_uuid");
        }
        if (access.academy$executionKnownUuids().contains(authorizedId)
                && lookup.academy$executionByUuid().get(authorizedId) == null
                || access.academy$executionKnownUuids().contains(target.getUUID())
                && lookup.academy$executionByUuid().get(target.getUUID()) == null) {
            remaining.add("manager.known_uuids");
        }
        if (tickListContains(((MisakaServerLevelStateAccess) level).academy$getLifecycleTickList(), target)) {
            remaining.add("tick_list");
        }
        if (tracked.values().stream().anyMatch(value -> value instanceof MisakaTrackedEntityState state
                && state.academy$trackedEntity() == target)) remaining.add("tracking");
        if (((ExecutionServerLevelAccess) level).academy$executionNavigatingMobs().stream()
                .anyMatch(value -> value == target)) remaining.add("navigation");
        var sections = ((PersistentEntitySectionManagerAccessor<?>) manager).academy$getSectionStorage();
        if (sectionContains(sections, target)) remaining.add("sections");
        if (level.dragonParts().stream().anyMatch(part -> part.getParent() == target)) remaining.add("multipart");
        return List.copyOf(remaining);
    }

    public static void cleanLookup(EntityLookup<?> lookup, Entity target) {
        var access = (ExecutionEntityLookupAccess) lookup;
        access.academy$executionById().values().removeIf(value -> value == target);
        access.academy$executionByUuid().values().removeIf(value -> value == target);
    }
    public static void cleanSections(EntitySectionStorage<?> storage, Entity target) {
        for (var section : ((ExecutionEntitySectionsAccess) storage).academy$executionSections().values()) {
            var instances = (ExecutionClassInstancesAccess) ((ExecutionEntitySectionAccess) section)
                    .academy$executionStorage();
            instances.academy$executionAllInstances().removeIf(value -> value == target);
            for (var values : instances.academy$executionByClass().values()) {
                values.removeIf(value -> value == target);
            }
        }
    }

    public static void cleanTickList(EntityTickList ticks, Entity target) {
        var access = (ExecutionEntityTickListAccess) ticks;
        access.academy$executionEnsureMutable();
        access.academy$executionActive().values().removeIf(value -> value == target);
        if (access.academy$executionIterated() == null) {
            access.academy$executionPassive().values().removeIf(value -> value == target);
        }
    }

    public static boolean tickListContains(EntityTickList ticks, Entity target) {
        var access = (ExecutionEntityTickListAccess) ticks;
        return access.academy$executionActive().values().stream().anyMatch(value -> value == target)
                || access.academy$executionPassive().values().stream().anyMatch(value -> value == target);
    }
    public static boolean sectionContains(EntitySectionStorage<?> storage, Entity target) {
        return ((ExecutionEntitySectionsAccess) storage).academy$executionSections().values().stream()
                .anyMatch(section -> {
                    var instances = (ExecutionClassInstancesAccess) ((ExecutionEntitySectionAccess) section)
                            .academy$executionStorage();
                    return instances.academy$executionAllInstances().stream().anyMatch(value -> value == target)
                            || instances.academy$executionByClass().values().stream()
                            .anyMatch(values -> values.stream().anyMatch(value -> value == target));
                });
    }
}
