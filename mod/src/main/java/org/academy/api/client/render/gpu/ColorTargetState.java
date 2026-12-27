package org.academy.api.client.render.gpu;

import java.util.Optional;

public record ColorTargetState(Optional<BlendFunction> blendFunction, GpuFormat format, int writeMask) {
    public static final int WRITE_COLOR = 7;
    public static final ColorTargetState DEFAULT = new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 15);

    public ColorTargetState(BlendFunction blend) {
        this(Optional.of(blend), GpuFormat.RGBA8_UNORM, 15);
    }
}
