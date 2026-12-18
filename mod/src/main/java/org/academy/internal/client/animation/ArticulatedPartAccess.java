package org.academy.internal.client.animation;

import org.jspecify.annotations.Nullable;

public interface ArticulatedPartAccess {
    @Nullable JointBendField academy$getBendField();

    void academy$setBendField(@Nullable JointBendField field);
}
