package org.academy.mixin.client;

import net.minecraft.client.particle.Particle;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalParticleHistory.QuadAccess;
import org.academy.internal.client.time.TemporalParticleHistory.Sample;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalSpatialPresentation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(Particle.class)
public abstract class MixinTemporalParticle implements TemporalSpatialPresentation.ParticleClock, TemporalParticleHistory.Access {
    @Unique
    private @Nullable UUID academy$emitter;
    @Unique
    private @Nullable TemporalAccumulator academy$credit;
    @Unique
    private double academy$scale = 1.0D;

    @Override
    public @Nullable UUID academy$emitter() {
        return academy$emitter;
    }

    @Override
    public void academy$emitter(@Nullable UUID source) {
        academy$emitter = source;
    }

    @Override
    public TemporalReplayClient.@Nullable Track academy$particleTrack() {
        var particle = Particle.class.cast(this);
        return TemporalParticleHistory.track(particle.level, academy$emitter, particle.x, particle.y, particle.z);
    }

    @Override
    public Sample academy$captureParticle() {
        var particle = Particle.class.cast(this);
        return new Sample(particle.x, particle.y, particle.z, particle.xd, particle.yd, particle.zd, particle.age, particle.lifetime, particle.onGround, particle.stoppedByCollision,
                this instanceof QuadAccess quad ? quad.academy$captureAppearance() : null);
    }

    @Override
    public void academy$restoreParticle(Sample sample, boolean interpolate) {
        var particle = Particle.class.cast(this);
        particle.xo = interpolate ? particle.x : sample.x();
        particle.yo = interpolate ? particle.y : sample.y();
        particle.zo = interpolate ? particle.z : sample.z();
        particle.setPos(sample.x(), sample.y(), sample.z());
        particle.setParticleSpeed(sample.dx(), sample.dy(), sample.dz());
        particle.age = sample.age();
        particle.lifetime = sample.lifetime();
        particle.onGround = sample.onGround();
        particle.stoppedByCollision = sample.stoppedByCollision();
        particle.removed = false;
        academy$credit = null;
        academy$scale = 1.0D;
        if (this instanceof QuadAccess quad && sample.appearance() != null) {
            quad.academy$restoreAppearance(sample.appearance(), interpolate);
        }
    }

    @Override
    public int academy$particleTicks() {
        var particle = Particle.class.cast(this);
        academy$scale = TemporalSpatialPresentation.particleScale(particle.level, academy$emitter, particle.x, particle.y, particle.z);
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
        var particle = Particle.class.cast(this);
        if (TemporalReplayClient.active()) {
            var track = academy$particleTrack();
            if (track != null && track.playing()) return TemporalParticleHistory.phase(track, partialTick);
        }
        if (academy$scale == 0.0D
                || TemporalSpatialPresentation.particleScale(particle.level, academy$emitter, particle.x, particle.y, particle.z) == 0.0D)
            return 1.0F;
        return academy$credit == null || academy$scale >= 1.0D ? partialTick
                : (float) Math.clamp(academy$credit.credit() + partialTick * academy$scale, 0.0D, 1.0D);
    }
}
