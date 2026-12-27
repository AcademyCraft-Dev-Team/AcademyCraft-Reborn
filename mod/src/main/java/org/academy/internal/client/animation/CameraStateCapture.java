package org.academy.internal.client.animation;

import net.minecraft.client.DeltaTracker;
import org.academy.api.client.render.state.CameraRenderState;

public interface CameraStateCapture {
    void academy$finishCamera(CameraRenderState state, DeltaTracker tracker);
}
