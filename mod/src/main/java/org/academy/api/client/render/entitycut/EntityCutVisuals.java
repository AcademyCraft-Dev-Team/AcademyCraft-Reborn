package org.academy.api.client.render.entitycut;

import org.academy.AcademyVisualServices;


public final class EntityCutVisuals {
    private EntityCutVisuals() {
    }

    public static void registerSnapshotProvider(EntityVisualSnapshotProvider provider) {
        AcademyVisualServices.registerSnapshotProvider(provider);
    }
}
