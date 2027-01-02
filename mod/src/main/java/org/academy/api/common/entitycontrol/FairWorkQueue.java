package org.academy.api.common.entitycontrol;

import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

public final class FairWorkQueue<T> {
    private final LinkedHashMap<Object, LinkedHashMap<Object, LinkedHashSet<T>>> owners = new LinkedHashMap<>();
    private final Map<T, Assignment> assignments = new HashMap<>();

    public void add(Object owner, Object group, T task) {
        remove(task);
        assignments.put(task, new Assignment(owner, group));
        owners.computeIfAbsent(owner, ignored -> new LinkedHashMap<>())
                .computeIfAbsent(group, ignored -> new LinkedHashSet<>()).add(task);
    }

    public void remove(T task) {
        var assignment = assignments.remove(task);
        if (assignment == null) return;
        var groups = owners.get(assignment.owner);
        var tasks = groups.get(assignment.group);
        tasks.remove(task);
        if (tasks.isEmpty()) groups.remove(assignment.group);
        if (groups.isEmpty()) owners.remove(assignment.owner);
    }

    public @Nullable T next() {
        if (owners.isEmpty()) return null;
        var owner = owners.pollFirstEntry();
        var group = owner.getValue().pollFirstEntry();
        var task = group.getValue().removeFirst();
        group.getValue().add(task);
        owner.getValue().put(group.getKey(), group.getValue());
        owners.put(owner.getKey(), owner.getValue());
        return task;
    }

    public int size() {
        return assignments.size();
    }

    public void rotateStart() {
        next();
    }

    public void clear() {
        owners.clear();
        assignments.clear();
    }

    private record Assignment(Object owner, Object group) {
    }
}
