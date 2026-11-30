package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.client.time.TemporalSpatialPresentation;
import org.academy.internal.common.network.TemporalVisualFields;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Particle.class)
public abstract class MixinTemporalParticle implements TemporalSpatialPresentation.ParticleClock {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;
    @Unique private @Nullable TemporalAccumulator academy$credit;
    @Unique private double academy$scale = 1.0D;

    @Override
    public int academy$particleTicks() {
        academy$scale = TemporalSpatialPresentation.scale(level, TemporalVisualFields.PARTICLE, x, y, z);
        if (academy$scale == 1.0D) {
            academy$credit = null;
            return 1;
        }
        if (academy$scale == 0.0D) {
            academy$credit = null;
            return 0;
        }
        if (academy$credit == null) academy$credit = new TemporalAccumulator();
        return academy$credit.advance(academy$scale, 8);
    }

    @Override
    public float academy$particlePhase(float partialTick) {
        if (academy$scale == 0.0D
                || TemporalSpatialPresentation.scale(level, TemporalVisualFields.PARTICLE, x, y, z) == 0.0D) return 1.0F;
        return academy$credit == null || academy$scale >= 1.0D ? partialTick
                : (float) Math.clamp(academy$credit.credit() + partialTick * academy$scale, 0.0D, 1.0D);
    }
}
