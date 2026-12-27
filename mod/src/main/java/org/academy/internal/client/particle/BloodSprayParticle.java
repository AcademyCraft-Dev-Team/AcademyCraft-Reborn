package org.academy.internal.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

public final class BloodSprayParticle extends TextureSheetParticle {
    private static final int MIN_LIFETIME = 50;
    private static final int RANDOM_LIFETIME = 21;
    private static final int FADE_TICKS = 20;
    private static final float INITIAL_ALPHA = 0.78f;

    private final Quaternionf surfaceRotation;

    private BloodSprayParticle(ClientLevel level, double x, double y, double z,
                               double normalX, double normalY, double normalZ,
                               SpriteSet sprites) {
        super(level, x, y, z);
        setSprite(sprites.get(random));
        surfaceRotation = surfaceRotation(normalX, normalY, normalZ);
        lifetime = MIN_LIFETIME + random.nextInt(RANDOM_LIFETIME);
        quadSize = 0.8f + random.nextFloat() * 0.6f;
        hasPhysics = false;
        rCol = 0.82f;
        gCol = 0.03f;
        bCol = 0.03f;
        alpha = INITIAL_ALPHA;
        roll = random.nextFloat() * Mth.TWO_PI;
        oRoll = roll;
    }

    private static Quaternionf surfaceRotation(double normalX, double normalY, double normalZ) {
        if (Math.abs(normalY) > 0.5) {
            return new Quaternionf().rotateX(normalY > 0.0 ? -Mth.HALF_PI : Mth.HALF_PI);
        }
        if (Math.abs(normalX) > 0.5) {
            return new Quaternionf().rotateY(normalX > 0.0 ? Mth.HALF_PI : -Mth.HALF_PI);
        }
        if (normalZ < -0.5) {
            return new Quaternionf().rotateY(Mth.PI);
        }
        return new Quaternionf();
    }

    @Override
    public void render(VertexConsumer output, Camera camera, float partialTick) {
        var rotation = new Quaternionf(surfaceRotation);
        if (roll != 0.0f) {
            rotation.rotateZ(Mth.lerp(partialTick, oRoll, roll));
        }
        renderRotatedQuad(output, camera, rotation, partialTick);
    }

    @Override
    public void tick() {
        super.tick();
        if (age > lifetime - FADE_TICKS) {
            alpha = INITIAL_ALPHA * Math.max(0.0f, (float) (lifetime - age) / FADE_TICKS);
        }
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double xSpeed, double ySpeed, double zSpeed) {
            return new BloodSprayParticle(
                    level, x, y, z, xSpeed, ySpeed, zSpeed, sprites
            );
        }
    }
}
