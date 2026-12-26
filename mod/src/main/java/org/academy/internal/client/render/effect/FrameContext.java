package org.academy.internal.client.render.effect;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

public record FrameContext(
        Vector3f cameraPos,
        Vec3 cameraPosition,
        float gameTime,
        float partialTick,
        float dt,
        Matrix4f projectionMatrix,
        Matrix4f viewRotationMatrix,
        @Nullable GpuBufferSlice projectionUniform
) {
}
