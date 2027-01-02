package org.academy.internal.client.model;

import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;

final class DarkmatterCreatureLowDetailGeometry {
    private DarkmatterCreatureLowDetailGeometry() {
    }

    static LayerDefinition createBodyLayer() {
        return DarkmatterCreatureGeometry.createBodyLayer(false);
    }

    static CubeListBuilder elytra(boolean left) {
        return CubeListBuilder.create().texOffs(0, 0).addBox(left ? -3.6f : 0, -1, -2.4f, 3.6f, 1.62f, 7.75f);
    }

    static CubeListBuilder dorsalCannon() {
        return CubeListBuilder.create().texOffs(0, 0).addBox(-0.9f, -0.8f, -4.1f, 1.8f, 1.6f, 4.1f);
    }
}
