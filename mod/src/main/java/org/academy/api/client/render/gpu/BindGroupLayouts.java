package org.academy.api.client.render.gpu;

import static org.academy.api.client.render.gpu.UniformType.*;

public final class BindGroupLayouts {
    public static final BindGroupLayout DYNAMIC_TRANSFORMS = block("DynamicTransforms");
    public static final BindGroupLayout GLOBALS = block("Globals");
    public static final BindGroupLayout PROJECTION = block("Projection");
    public static final BindGroupLayout SAMPLER0 = sampler("Sampler0");
    public static final BindGroupLayout SAMPLER1 = sampler("Sampler1");
    public static final BindGroupLayout SAMPLER0_SAMPLER1 = BindGroupLayout.builder()
            .withUniform("Sampler0", COMBINED_IMAGE_SAMPLER)
            .withUniform("Sampler1", COMBINED_IMAGE_SAMPLER).build();

    private static BindGroupLayout block(String name) {
        return BindGroupLayout.builder().withUniform(name, UNIFORM_BUFFER).build();
    }

    private static BindGroupLayout sampler(String name) {
        return BindGroupLayout.builder().withUniform(name, COMBINED_IMAGE_SAMPLER).build();
    }

    private BindGroupLayouts() {}
}
