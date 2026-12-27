package org.academy.api.common.ability.sovereignty;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

final class LeaseBook {
    private final Map<Object, ResourceLocation> sources = new HashMap<>();
    private final Map<ResourceLocation, Object> skills = new HashMap<>();
    private final Consumer<Boolean> changed;

    LeaseBook(Consumer<Boolean> changed) {
        this.changed = changed;
    }

    SovereigntyLease grant(ResourceLocation source) {
        var token = new Object();
        add(source, token);
        return () -> release(token);
    }

    private void add(ResourceLocation source, Object token) {
        sources.put(token, Objects.requireNonNull(source));
        if (sources.size() == 1) changed.accept(true);
    }

    private void release(Object token) {
        if (sources.remove(token) != null && sources.isEmpty()) changed.accept(false);
    }

    void maintain(ResourceLocation source, boolean active) {
        if (active) {
            if (skills.containsKey(source)) return;
            var token = new Object();
            skills.put(source, token);
            add(source, token);
        } else {
            var token = skills.remove(source);
            if (token != null) release(token);
        }
    }

    void clear() {
        skills.clear();
        if (sources.isEmpty()) return;
        sources.clear();
        changed.accept(false);
    }
}
