package org.academy.internal.client.renderer.entity.state;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.joml.Vector3f;

public final class RelaySatelliteRenderState extends EntityRenderState {
    public final Vector3f trailVelocity = new Vector3f();
    public float spin;
    public boolean crashing;
    public boolean launching;
}
