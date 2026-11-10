package org.academy.internal.server.entity;

import net.minecraft.world.entity.Entity;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Shared by every lease of a state, so an instance replacement preserves source ownership. */
final class SuppressionSubject {
    private static final Map<VitalSuppressionState, SuppressionSubject> SUBJECTS = new WeakHashMap<>();
    private WeakReference<Entity> entity;

    private SuppressionSubject(Entity entity) { this.entity = new WeakReference<>(entity); }

    static synchronized SuppressionSubject of(VitalSuppressionState state, Entity entity) {
        return SUBJECTS.computeIfAbsent(state, ignored -> new SuppressionSubject(entity));
    }

    static synchronized void rebind(VitalSuppressionState state, Entity entity) {
        of(state, entity).entity = new WeakReference<>(entity);
    }

    Entity get() { return entity.get(); }
}
