package org.academy.api.server.entity;

import net.minecraft.world.entity.LivingEntity;
import org.academy.AcademyCraft;
import org.jspecify.annotations.Nullable;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Optional, explicitly registered adapters; the base game has no dependency on an Agent. */
public final class CombatHealthAdapters {
    private static final CopyOnWriteArrayList<CombatHealthAdapter> ADAPTERS = new CopyOnWriteArrayList<>();
    private static final Set<CombatHealthAdapter> FAILED = ConcurrentHashMap.newKeySet();
    private CombatHealthAdapters() {}

    public static synchronized void register(CombatHealthAdapter adapter) {
        Objects.requireNonNull(adapter);
        Objects.requireNonNull(adapter.id());
        for (var current : ADAPTERS) if (current.id().equals(adapter.id())) {
            if (current == adapter) return;
            throw new IllegalArgumentException("Duplicate combat health adapter " + adapter.id());
        }
        ADAPTERS.add(adapter);
    }

    /** Ambiguous authorities fail closed rather than selecting by registration order. */
    public static @Nullable CombatHealthAdapter resolve(LivingEntity subject) {
        CombatHealthAdapter selected = null;
        for (var adapter : ADAPTERS) if (supports(adapter, subject)) {
            if (selected != null) return null;
            selected = adapter;
        }
        return selected;
    }

    private static boolean supports(CombatHealthAdapter adapter, LivingEntity subject) {
        if (FAILED.contains(adapter)) return false;
        try { return adapter.supports(subject); }
        catch (RuntimeException | LinkageError failure) { failed(adapter, failure); return false; }
    }

    public static float current(CombatHealthAdapter adapter, LivingEntity subject) {
        try { return adapter.current(subject); }
        catch (RuntimeException | LinkageError failure) { failed(adapter, failure); return Float.NaN; }
    }

    /** Null means provider failure: callers may continue through their ordinary compatibility route. */
    public static @Nullable Boolean write(CombatHealthAdapter adapter, LivingEntity subject, float value) {
        try { return adapter.writeCurrent(subject, value); }
        catch (RuntimeException | LinkageError failure) { failed(adapter, failure); return null; }
    }

    private static void failed(CombatHealthAdapter adapter, Throwable failure) {
        if (FAILED.add(adapter)) AcademyCraft.LOGGER.warn(
                "Combat health adapter {} disabled after failure", adapter.getClass().getName(), failure);
    }
}
