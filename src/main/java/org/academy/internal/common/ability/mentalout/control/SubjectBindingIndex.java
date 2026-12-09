package org.academy.internal.common.ability.mentalout.control;

import org.academy.api.common.entitycontrol.ControlCapability;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Mutated under the server-state lock; snapshots remain stable during adapter callbacks. */
final class SubjectBindingIndex<T> {
    private final Map<UUID, Bindings<T>> subjects = new HashMap<>();
    private @Nullable List<T> snapshot;

    @Nullable T get(UUID subject, ControlCapability capability) {
        var bindings = subjects.get(subject);
        return bindings == null ? null : bindings.values.get(capability);
    }

    void put(UUID subject, ControlCapability capability, T binding) {
        var bindings = subjects.computeIfAbsent(subject, ignored -> new Bindings<>());
        bindings.values.put(capability, binding);
        bindings.snapshot = null;
        snapshot = null;
    }

    void remove(UUID subject, ControlCapability capability) {
        var bindings = subjects.get(subject);
        if (bindings == null || bindings.values.remove(capability) == null) return;
        if (bindings.values.isEmpty()) subjects.remove(subject);
        else bindings.snapshot = null;
        snapshot = null;
    }

    List<T> removeSubject(UUID subject) {
        var bindings = subjects.remove(subject);
        if (bindings == null) return List.of();
        snapshot = null;
        return bindings.snapshot();
    }

    List<T> forSubject(UUID subject) {
        var bindings = subjects.get(subject);
        return bindings == null ? List.of() : bindings.snapshot();
    }

    List<T> snapshot() {
        if (snapshot == null) {
            var all = new ArrayList<T>();
            for (var bindings : subjects.values()) all.addAll(bindings.values.values());
            snapshot = List.copyOf(all);
        }
        return snapshot;
    }

    boolean isEmpty() {
        return subjects.isEmpty();
    }

    void clear() {
        subjects.clear();
        snapshot = null;
    }

    private static final class Bindings<T> {
        private final EnumMap<ControlCapability, T> values = new EnumMap<>(ControlCapability.class);
        private @Nullable List<T> snapshot;

        List<T> snapshot() {
            if (snapshot == null) snapshot = List.copyOf(values.values());
            return snapshot;
        }
    }
}
