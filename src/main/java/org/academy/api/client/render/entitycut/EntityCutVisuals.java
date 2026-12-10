package org.academy.api.client.render.entitycut;

import org.academy.internal.client.render.entitycut.EntityCutClient;

/** Shared two-piece death presentation, independent of ability category and damage calculation. */
public final class EntityCutVisuals {
    private EntityCutVisuals() {}

    /** Registers the original posed surfaces for death cuts, live perforation and detached fragments.
     * Call during client initialization; the provider must capture the uncut mesh without calling capture again. */
    public static void registerSnapshotProvider(EntityVisualSnapshotProvider provider) {
        EntityCutClient.registerProvider(provider);
    }
}
