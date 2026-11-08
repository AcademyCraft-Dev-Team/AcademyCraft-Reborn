package org.academy.api.client.render.entitycut;

import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutMesh;

import java.util.Map;

/** Owned geometry in axes parallel to the world, relative to origin; no mutable entity/model state. */
public record EntityVisualSnapshot(CutMesh mesh, Map<Integer, RenderType> materials, Vec3 origin,
                                   Vec3 velocity, int omittedSubmissions) {
    public EntityVisualSnapshot {
        materials = Map.copyOf(materials);
    }

    public EntityVisualSnapshot(CutMesh mesh, Map<Integer, RenderType> materials, Vec3 origin, int omittedSubmissions) {
        this(mesh, materials, origin, Vec3.ZERO, omittedSubmissions);
    }
}
