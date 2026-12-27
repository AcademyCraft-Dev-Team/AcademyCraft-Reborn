package org.academy.internal.client.renderer.entity.state;

import org.academy.api.client.render.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import org.joml.Vector3f;

public final class OrbitalStrikeProxyRenderState extends EntityRenderState {
    public boolean firing;
    public boolean hyper;
    public BlockPos impact = BlockPos.ZERO;
    public float spin;

    public final Vector3f beamEndRelative = new Vector3f();
}
