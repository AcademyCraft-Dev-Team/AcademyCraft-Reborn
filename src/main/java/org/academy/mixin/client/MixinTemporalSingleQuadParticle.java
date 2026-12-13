package org.academy.mixin.client;

import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.academy.internal.client.time.TemporalParticleHistory.Appearance;
import org.academy.internal.client.time.TemporalParticleHistory.QuadAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(SingleQuadParticle.class)
public abstract class MixinTemporalSingleQuadParticle implements QuadAccess {
    @Shadow protected float rCol;
    @Shadow protected float gCol;
    @Shadow protected float bCol;
    @Shadow protected float alpha;
    @Shadow protected float roll;
    @Shadow protected float oRoll;
    @Shadow protected float quadSize;
    @Shadow protected TextureAtlasSprite sprite;

    @Override
    public Appearance academy$captureAppearance() {
        return new Appearance(sprite, rCol, gCol, bCol, alpha, roll, quadSize);
    }

    @Override
    public void academy$restoreAppearance(Appearance appearance, boolean interpolate) {
        sprite = appearance.sprite();
        rCol = appearance.red();
        gCol = appearance.green();
        bCol = appearance.blue();
        alpha = appearance.alpha();
        oRoll = interpolate ? roll : appearance.roll();
        roll = appearance.roll();
        quadSize = appearance.size();
    }
}
