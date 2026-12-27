package org.academy.addon.client.renderer.entity.state;

import net.minecraft.util.Mth;
import org.academy.addon.common.world.entity.skill.DarkmatterCutSlash;

public final class DarkmatterCutSlashRenderState {
    public float progress;
    public float scale;
    public float xRot;
    public float yRot;
    public int direction;

    public void update(DarkmatterCutSlash entity, float partialTick) {
        progress = Mth.clamp((entity.tickCount + partialTick) / entity.getDuration(), 0, 1);
        scale = entity.getScale();
        xRot = entity.getXRot();
        yRot = entity.getYRot();
        direction = entity.getSwingDirection();
    }
}
