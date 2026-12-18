package org.academy.api.client.render.entitycut;

import org.academy.internal.client.render.entitycut.EntityCutClient;

public final class EntityCutVisuals {
    private EntityCutVisuals() {}

    public static void registerSnapshotProvider(EntityVisualSnapshotProvider provider) {
        EntityCutClient.registerProvider(provider);
    }
}
