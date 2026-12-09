package org.academy.internal.client.animation;

import org.jspecify.annotations.Nullable;

/**
 * Mixin duck interface implemented by {@link net.minecraft.client.model.geom.ModelPart}
 * to attach a transient per-frame {@link JointBendField} for Epic Fight-style curved joints.
 */
public interface ArticulatedPartAccess {
    @Nullable JointBendField academy$getBendField();

    void academy$setBendField(@Nullable JointBendField field);
}
