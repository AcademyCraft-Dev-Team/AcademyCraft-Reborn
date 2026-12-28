package org.academy.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import org.academy.api.server.time.TemporalAccumulator;
import org.academy.internal.client.time.TemporalParticleHistory;
import org.academy.internal.client.time.TemporalParticleHistory.QuadAccess;
import org.academy.internal.client.time.TemporalParticleHistory.Sample;
import org.academy.internal.client.time.TemporalReplayClient;
import org.academy.internal.client.time.TemporalSpatialPresentation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(Particle.class)
public abstract class MixinTemporalParticle implements TemporalSpatialPresentation.ParticleClock, TemporalParticleHistory.Access {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double xo;
    @Shadow protected double yo;
    @Shadow protected double zo;
    @Shadow protected double x;
    @Shadow protected double y;
    @Shadow protected double z;
    @Shadow protected double xd;
    @Shadow protected double yd;
    @Shadow protected double zd;
    @Shadow protected int age;
    @Shadow protected int lifetime;
    @Shadow protected boolean removed;
    @Shadow protected boolean onGround;
    @Shadow private boolean stoppedByCollision;
    @Unique private @Nullable UUID academy$emitter;
    @Unique private @Nullable TemporalAccumulator academy$credit;
    @Unique private double academy$scale = 1.0D;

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
        return TemporalParticleHistory.track(level, academy$emitter, x, y, z);
    }

    @Override
    public Sample academy$captureParticle() {
        return new Sample(x, y, z, xd, yd, zd, age, lifetime, onGround, stoppedByCollision,
                this instanceof QuadAccess quad ? quad.academy$captureAppearance() : null);
    }

    @Override
    public void academy$restoreParticle(Sample sample, boolean interpolate) {
        xo = interpolate ? x : sample.x();
        yo = interpolate ? y : sample.y();
        zo = interpolate ? z : sample.z();
        var particle = Particle.class.cast(this);
        particle.setPos(sample.x(), sample.y(), sample.z());
        particle.setParticleSpeed(sample.dx(), sample.dy(), sample.dz());
        age = sample.age();
        lifetime = sample.lifetime();
        onGround = sample.onGround();
        stoppedByCollision = sample.stoppedByCollision();
        removed = false;
        academy$credit = null;
        academy$scale = 1.0D;
        if (this instanceof QuadAccess quad && sample.appearance() != null) {
            quad.academy$restoreAppearance(sample.appearance(), interpolate);
        }
    }

    @Override
    public int academy$particleTicks() {
        academy$scale = TemporalSpatialPresentation.particleScale(level, academy$emitter, x, y, z);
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
        if (TemporalReplayClient.active()) {
            var track = academy$particleTrack();
            if (track != null && track.playing()) return TemporalParticleHistory.phase(track, partialTick);
        }
        if (academy$scale == 0.0D
                || TemporalSpatialPresentation.particleScale(level, academy$emitter, x, y, z) == 0.0D) return 1.0F;
        return academy$credit == null || academy$scale >= 1.0D ? partialTick
                : (float) Math.clamp(academy$credit.credit() + partialTick * academy$scale, 0.0D, 1.0D);
    }
}
