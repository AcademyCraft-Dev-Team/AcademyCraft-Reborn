package org.academy.internal.client.renderer.entity;

import org.academy.api.client.render.state.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import org.academy.api.client.render.state.EntityRenderState;
import org.academy.internal.common.world.entity.skill.Arc;

public class ArcRenderer extends EntityRenderer<Arc, EntityRenderState> {
    public ArcRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public EntityRenderState createRenderState() {
        return new EntityRenderState();
    }
}
