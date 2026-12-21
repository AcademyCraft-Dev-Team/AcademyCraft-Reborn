package org.academy.api.client.render.vfx;

import net.minecraft.world.phys.Vec3;

public record VfxFrameContext(VfxCamera camera, float dt, float gameTime, float partialTick, Vec3 cameraPosition) {
    public VfxFrameContext(VfxCamera camera, float dt, float gameTime, float partialTick) {
        this(camera, dt, gameTime, partialTick, new Vec3(camera.pos()));
    }
}
