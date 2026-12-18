package org.academy.internal.client.ability;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing.Client.PlatinumExecutionVfxClient;
import org.academy.internal.client.render.entitycut.FrozenExecutionClient;
import org.academy.internal.common.network.EntityExecutionAckPacket;
import org.academy.internal.common.network.EntityExecutionStatePacket;
import org.academy.internal.server.entity.EntityExecutionRuntime;
import org.academy.internal.server.entity.EntityExecutionWorldCleanup;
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
                    org.academy.internal.client.render.entitycut.EntityCutClient.retainBeforeRemoval(target);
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

    private record LevelMirror(@Nullable ClientLevel level, Map<UUID, WeakReference<Entity>> terminal) {}

    private static Set<Entity> findSubjects(ClientLevel level, UUID targetId) {
        var subjects = Collections.newSetFromMap(new IdentityHashMap<Entity, Boolean>());
        Consumer<Entity> collect = entity -> {
            if (!(entity instanceof Player) && entity.getUUID().equals(targetId)) subjects.add(entity);
        };
        var storage = level;
        var manager = storage.entityStorage;
        var lookup = manager.entityStorage;
        lookup.byId.values().forEach(collect);
        lookup.byUuid.values().forEach(collect);
        var sections = manager.sectionStorage;
        for (var section : sections.sections.values()) {
            var instances = section.storage;
            instances.allInstances.forEach(collect);
            for (var values : instances.byClass.values()) values.forEach(collect);
        }
        var ticks = storage.tickingEntities;
        ticks.active.values().forEach(collect);
        ticks.passive.values().forEach(collect);
        for (var part : level.dragonParts()) collect.accept(part.getParent());
        return subjects;
    }

    private static void cleanSubject(ClientLevel level, Entity target) {
        var storage = level;
        var manager = storage.entityStorage;
        var lookup = manager.entityStorage;
        var idOccupant = lookup.byId.get(target.getId());
        var uuidOccupant = lookup.byUuid.get(target.getUUID());

        if ((idOccupant == null || idOccupant == target) && (uuidOccupant == null || uuidOccupant == target)) {
            try {
                target.remove(Entity.RemovalReason.KILLED);
            } catch (RuntimeException ignored) {

            }
        }
        EntityExecutionWorldCleanup.cleanLookup(manager.entityStorage, target);
        EntityExecutionWorldCleanup.cleanSections(manager.sectionStorage, target);
        EntityExecutionWorldCleanup.cleanTickList(storage.tickingEntities, target);
        level.dragonParts().removeIf(part -> part.getParent() == target);
        target.removalReason = Entity.RemovalReason.KILLED;
    }
}
