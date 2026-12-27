package org.academy.internal.server.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.phys.AABB;
import org.academy.internal.common.world.entity.misaka.protection.MisakaTrackedEntityState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EntityExecutionWorldCleanup {
    private EntityExecutionWorldCleanup() {
    }

    public record IndexedTarget(Entity entity, UUID indexedId) {}

    public static List<IndexedTarget> scanLoadedBoxes(ServerLevel level, @Nullable AABB bounds) {
        var manager = level.entityManager;
        var sections = manager.sectionStorage;
        var matches = new IdentityHashMap<Entity, UUID>();
        for (var section : sections.sections.values()) {
            var instances = section.storage;
            scanBoxes(matches, bounds, instances.allInstances);
            for (var typed : instances.byClass.values()) scanBoxes(matches, bounds, typed);
        }

        var lookup = manager.visibleEntityStorage;
        scanBoxes(matches, bounds, lookup.byId.values());
        lookup.byUuid.forEach((id, entity) -> {
            if (intersects(entity, bounds)) matches.put(entity, id);
        });
        var ticks = level.entityTickList;
        scanBoxes(matches, bounds, ticks.active.values());
        var iterated = ticks.iterated;
        if (iterated != null && iterated != ticks.active) {
            scanBoxes(matches, bounds, iterated.values());
        }
        var tracked = level.getChunkSource().chunkMap.entityMap;
        for (var entry : tracked.values()) {
            if (entry instanceof MisakaTrackedEntityState state) {
                var entity = state.academy$trackedEntity();
                if (intersects(entity, bounds)) matches.putIfAbsent(entity, entity.getUUID());
            }
        }
        scanBoxes(matches, bounds, level.navigatingMobs);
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
        var manager = level.entityManager;
        var access = manager;
        var lookup = access.visibleEntityStorage;
        var knownIdentities = new HashSet<UUID>();
        knownIdentities.add(authorizedId);
        knownIdentities.add(target.getUUID());
        for (var entry : lookup.byUuid.entrySet()) {
            if (entry.getValue() == target) knownIdentities.add(entry.getKey());
        }

        for (var entry : lookup.byId.int2ObjectEntrySet()) {
            if (entry.getValue() == target) {
                target.setId(entry.getIntKey());
                break;
            }
        }
        for (var entry : lookup.byUuid.entrySet()) {
            if (entry.getValue() == target) {
                target.setUUID(entry.getKey());
                break;
            }
        }
        try {
            target.remove(Entity.RemovalReason.KILLED);
        } catch (RuntimeException ignored) {

        }
        try {
            target.setRemoved(Entity.RemovalReason.KILLED);
        } catch (RuntimeException ignored) {

        }
        var sections = manager.sectionStorage;
        cleanLookup(access.visibleEntityStorage, target);
        cleanSections(sections, target);
        for (var identity : knownIdentities) {
            if (lookup.byUuid.get(identity) == null) {
                access.knownUuids.remove(identity);
            }
        }
        cleanTickList(level.entityTickList, target);
        level.navigatingMobs.removeIf(value -> value == target);
        var tracked = level.getChunkSource().chunkMap.entityMap;
        for (var entry : new ArrayList<>(tracked.int2ObjectEntrySet())) {
            if (!(entry.getValue() instanceof MisakaTrackedEntityState state)
                    || state.academy$trackedEntity() != target) continue;
            for (var connection : List.copyOf(state.academy$seenBy())) {
                state.academy$serverEntity().removePairing(connection.getPlayer());
            }
            state.academy$seenBy().clear();
            if (tracked.get(entry.getIntKey()) == entry.getValue()) tracked.remove(entry.getIntKey());
        }
        target.removalReason = Entity.RemovalReason.KILLED;
        level.getPartEntities().removeIf(part -> part.getParent() == target);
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
        var manager = level.entityManager;
        var access = manager;
        var lookup = access.visibleEntityStorage;
        var tracked = level.getChunkSource().chunkMap.entityMap;
        if (lookup.byId.values().stream().anyMatch(value -> value == target)) {
            remaining.add("lookup.by_id");
        }
        if (lookup.byUuid.values().stream().anyMatch(value -> value == target)) {
            remaining.add("lookup.by_uuid");
        }
        if (access.knownUuids.contains(authorizedId)
                && lookup.byUuid.get(authorizedId) == null
                || access.knownUuids.contains(target.getUUID())
                && lookup.byUuid.get(target.getUUID()) == null) {
            remaining.add("manager.known_uuids");
        }
        if (tickListContains(level.entityTickList, target)) {
            remaining.add("tick_list");
        }
        if (tracked.values().stream().anyMatch(value -> value instanceof MisakaTrackedEntityState state
                && state.academy$trackedEntity() == target)) remaining.add("tracking");
        if (level.navigatingMobs.stream()
                .anyMatch(value -> value == target)) remaining.add("navigation");
        var sections = manager.sectionStorage;
        if (sectionContains(sections, target)) remaining.add("sections");
        if (level.getPartEntities().stream().anyMatch(part -> part.getParent() == target)) remaining.add("multipart");
        return List.copyOf(remaining);
    }

    public static void cleanLookup(EntityLookup<?> lookup, Entity target) {
        var access = lookup;
        access.byId.values().removeIf(value -> value == target);
        access.byUuid.values().removeIf(value -> value == target);
    }
    public static void cleanSections(EntitySectionStorage<?> storage, Entity target) {
        for (var section : storage.sections.values()) {
            var instances = section.storage;
            instances.allInstances.removeIf(value -> value == target);
            for (var values : instances.byClass.values()) {
                values.removeIf(value -> value == target);
            }
        }
    }

    public static void cleanTickList(EntityTickList ticks, Entity target) {
        var access = ticks;
        access.ensureActiveIsNotIterated();
        access.active.values().removeIf(value -> value == target);
        if (access.iterated == null) {
            access.passive.values().removeIf(value -> value == target);
        }
    }

    public static boolean tickListContains(EntityTickList ticks, Entity target) {
        var access = ticks;
        return access.active.values().stream().anyMatch(value -> value == target)
                || access.passive.values().stream().anyMatch(value -> value == target);
    }
    public static boolean sectionContains(EntitySectionStorage<?> storage, Entity target) {
        return storage.sections.values().stream()
                .anyMatch(section -> {
                    var instances = section.storage;
                    return instances.allInstances.stream().anyMatch(value -> value == target)
                            || instances.byClass.values().stream()
                            .anyMatch(values -> values.stream().anyMatch(value -> value == target));
                });
    }
}
