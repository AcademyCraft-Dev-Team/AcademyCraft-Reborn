package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;

public record BeamCoreData(
        Vec3 pos,
        float yRot,
        float xRot,
        float length,
        float progress,
        boolean isCharging,
        float widthScale,
        float ballScale
) implements BeamData {
}
