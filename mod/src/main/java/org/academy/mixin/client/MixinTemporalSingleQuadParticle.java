package org.academy.mixin.client;

import net.minecraft.client.particle.SingleQuadParticle;
import org.academy.internal.client.time.TemporalParticleHistory.Appearance;
import org.academy.internal.client.time.TemporalParticleHistory.QuadAccess;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(SingleQuadParticle.class)
public abstract class MixinTemporalSingleQuadParticle implements QuadAccess {

    @Override
    public Appearance academy$captureAppearance() {
        var particle = SingleQuadParticle.class.cast(this);
        return new Appearance(particle.sprite, particle.rCol, particle.gCol, particle.bCol, particle.alpha, particle.roll, particle.quadSize);
    }

    @Override
    public void academy$restoreAppearance(Appearance appearance, boolean interpolate) {
        var particle = SingleQuadParticle.class.cast(this);
        particle.sprite = appearance.sprite();
        particle.rCol = appearance.red();
        particle.gCol = appearance.green();
        particle.bCol = appearance.blue();
        particle.alpha = appearance.alpha();
        particle.oRoll = interpolate ? particle.roll : appearance.roll();
        particle.roll = appearance.roll();
        particle.quadSize = appearance.size();
    }
}
