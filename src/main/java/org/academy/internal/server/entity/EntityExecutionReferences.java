package org.academy.internal.server.entity;

import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/** Bounded traversal of target-owned objects. External controller policy belongs to providers. */
final class EntityExecutionReferences {
    private static final int MAX_OBJECTS = 192;
    private final Entity target;
    private final Set<Object> objects = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<ServerBossEvent> bossEvents = Collections.newSetFromMap(new IdentityHashMap<>());

    EntityExecutionReferences(Entity target) {
        this.target = target;
        var queue = new ArrayDeque<Node>();
        queue.add(new Node(target, 0));
        while (!queue.isEmpty() && objects.size() < MAX_OBJECTS) {
            var node = queue.removeFirst();
            var value = node.value();
            if (value == null || objects.contains(value) || scalar(value.getClass())) continue;
            if (value instanceof Entity && value != target) continue;
            objects.add(value);
            if (value instanceof ServerBossEvent boss) {
                bossEvents.add(boss);
                continue;
            }
            if (node.depth() >= 3) continue;
            if (value instanceof Map<?, ?> map) {
                map.forEach((key, element) -> {
                    queue.addLast(new Node(key, node.depth() + 1));
                    queue.addLast(new Node(element, node.depth() + 1));
                });
            } else if (value instanceof Collection<?> collection) {
                for (var element : collection) queue.addLast(new Node(element, node.depth() + 1));
            } else if (value == target || inspectable(value.getClass())) {
                for (var field : fields(value.getClass())) {
                    if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                    var child = read(field, value);
                    if (child != null) queue.addLast(new Node(child, node.depth() + 1));
                }
            }
        }
    }

    void clean() {
        for (var event : bossEvents) {
            event.setVisible(false);
            event.removeAllPlayers();
        }
        for (var object : objects) {
            purge(object);
            if (object != target && !inspectable(object.getClass())) continue;
            for (var field : fields(object.getClass())) {
                var value = read(field, Modifier.isStatic(field.getModifiers()) ? null : object);
                purge(value);
                if (object != target && !Modifier.isFinal(field.getModifiers())
                        && !Modifier.isStatic(field.getModifiers()) && value == target) {
                    try {
                        if (field.trySetAccessible()) field.set(object, null);
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // Verification retains a pending result for inaccessible controllers.
                    }
                }
            }
        }
    }

    boolean referencesRemain() {
        if (bossEvents.stream().anyMatch(event -> event.isVisible() || !event.getPlayers().isEmpty())) return true;
        for (var object : objects) {
            if (contains(object)) return true;
            if (object != target && !inspectable(object.getClass())) continue;
            for (var field : fields(object.getClass())) {
                var value = read(field, Modifier.isStatic(field.getModifiers()) ? null : object);
                if (value == target || contains(value)) return true;
            }
        }
        return false;
    }

    private boolean matches(Object value) {
        return value == target || target.getUUID().equals(value);
    }

    private boolean contains(Object value) {
        if (value instanceof Map<?, ?> map) {
            return map.entrySet().stream().anyMatch(entry -> matches(entry.getKey()) || matches(entry.getValue()));
        }
        return value instanceof Collection<?> collection && collection.stream().anyMatch(this::matches);
    }

    private void purge(Object value) {
        try {
            if (value instanceof Map<?, ?> map) {
                map.entrySet().removeIf(entry -> matches(entry.getKey()) || matches(entry.getValue()));
            } else if (value instanceof Collection<?> collection) {
                collection.removeIf(this::matches);
            }
        } catch (RuntimeException ignored) {
            // Immutable or guarded containers are reported by referencesRemain.
        }
    }

    private static List<Field> fields(Class<?> type) {
        var fields = new ArrayList<Field>();
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (current != type && !inspectable(current)) break;
            fields.addAll(List.of(current.getDeclaredFields()));
        }
        return fields;
    }

    private static Object read(Field field, Object owner) {
        try {
            return field.trySetAccessible() ? field.get(owner) : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static boolean inspectable(Class<?> type) {
        var name = type.getPackageName();
        return !name.startsWith("java.") && !name.startsWith("javax.")
                && !name.startsWith("net.minecraft.") && !name.startsWith("net.neoforged.")
                && !name.startsWith("sun.") && !name.startsWith("jdk.");
    }

    private static boolean scalar(Class<?> type) {
        return type.isPrimitive() || type.isEnum() || Number.class.isAssignableFrom(type)
                || CharSequence.class.isAssignableFrom(type) || type == UUID.class || type == Class.class
                || type == Boolean.class || type == Character.class;
    }

    private record Node(Object value, int depth) {
    }
}
