package org.academy.api.client.render.vfxgraph.render;

import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;

import java.util.ArrayDeque;

final class VfxResources implements AutoCloseable {
    private final ArrayDeque<AutoCloseable> resources = new ArrayDeque<>();

    <T extends AutoCloseable> T own(T resource) {
        resources.push(resource);
        return resource;
    }

    @Override
    public void close() {
        var failures = new VfxCleanup();
        while (!resources.isEmpty()) {
            var resource = resources.pop();
            failures.attempt(() -> {
                try {
                    resource.close();
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
        }
        failures.finish();
    }
}
