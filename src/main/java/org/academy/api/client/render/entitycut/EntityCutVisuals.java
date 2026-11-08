package org.academy.api.client.render.entitycut;

import org.academy.internal.client.render.entitycut.EntityCutClient;

/** Shared two-piece death presentation, independent of ability category and damage calculation. */
public final class EntityCutVisuals {
    private EntityCutVisuals() {}

    /** Register during client initialization. Custom adapters are tried before the vanilla model adapter. */
    public static void registerSnapshotProvider(EntityVisualSnapshotProvider provider) {
        EntityCutClient.registerProvider(provider);
    }
}
