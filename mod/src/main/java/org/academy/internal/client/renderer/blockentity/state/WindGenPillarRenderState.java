package org.academy.internal.client.renderer.blockentity.state;

import org.academy.api.client.render.state.BlockEntityRenderState;
import org.academy.api.client.render.state.LightCoordsUtil;
import net.minecraft.world.level.block.entity.BlockEntity;

public class WindGenPillarRenderState extends BlockEntityRenderState {
    public int upperLight;

    public void extractUpperLight(BlockEntity entity) {
        var level = entity.getLevel();
        upperLight = level == null ? lightCoords : LightCoordsUtil.getLightCoords(level, entity.getBlockPos().above());
    }
}
