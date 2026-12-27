package org.academy.internal.client.renderer.entity.state;

import org.academy.api.client.render.state.EntityRenderState;
import org.joml.Vector3f;

public final class RelaySatelliteRenderState extends EntityRenderState {
    public float spin;
    public boolean crashing;
    public boolean launching;

    public final Vector3f trailVelocity = new Vector3f();
}
