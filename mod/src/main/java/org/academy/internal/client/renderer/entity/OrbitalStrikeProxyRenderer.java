package org.academy.internal.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.state.SubmitNodeCollector;
import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.academy.api.client.render.state.CameraRenderState;
import org.academy.internal.client.renderer.entity.state.OrbitalStrikeProxyRenderState;
import org.academy.internal.common.world.entity.misaka.OrbitalStrikeProxyEntity;

public final class OrbitalStrikeProxyRenderer
        extends EntityRenderer<OrbitalStrikeProxyEntity, OrbitalStrikeProxyRenderState> {
    public OrbitalStrikeProxyRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public OrbitalStrikeProxyRenderState createRenderState() {
        return new OrbitalStrikeProxyRenderState();
    }

    @Override
    public void extractRenderState(
            OrbitalStrikeProxyEntity entity,
            OrbitalStrikeProxyRenderState state,
            float partialTick
    ) {
        super.extractRenderState(entity, state, partialTick);
        state.firing = entity.isFiring();
        state.hyper = entity.isHyper();
        state.impact = entity.getImpact();
        state.spin = (entity.tickCount + partialTick) * 4.0f;
        var impact = state.impact;
        state.beamEndRelative.set(
                (float) (impact.getX() + 0.5 - entity.getX()),
                (float) (impact.getY() + 0.1 - entity.getY()),
                (float) (impact.getZ() + 0.5 - entity.getZ())
        );
    }

    @Override
    public void submit(
            OrbitalStrikeProxyRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            CameraRenderState camera
    ) {

    }

    @Override
    protected boolean affectedByCulling(OrbitalStrikeProxyEntity entity) {

        return false;
    }
}
