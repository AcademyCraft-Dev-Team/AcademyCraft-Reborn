package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.vfx.VfxRenderData;
import org.joml.Vector3f;

public interface BeamData extends VfxRenderData {
    Vec3 pos();

    default Vector3f relativeTo(Vec3 camera) {
        return pos().subtract(camera).toVector3f();
    }

    float yRot();

    float xRot();

    float length();

    float progress();

    boolean isCharging();

    float widthScale();

    float ballScale();
}
