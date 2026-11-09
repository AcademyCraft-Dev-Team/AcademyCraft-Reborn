package org.academy.api.common.vfx;

import net.minecraft.world.phys.Vec3;

/** Complete visual descriptions independent of damage, CP and client entity tracking. */
public sealed interface SkillVfxState {
    Vec3 position();

    default boolean oneShot() {
        return this instanceof Burst || this instanceof Smoke || this instanceof Slash
                || this instanceof DistortionRing || this instanceof DimensionCut;
    }

    record Smoke(Vec3 position, float size, float lifeModifier, int frame, int lifetimeTicks) implements SkillVfxState {
        public float alphaAt(float ageTicks) {
            if (ageTicks < 0 || ageTicks >= lifetimeTicks) return 0;
            float t = ageTicks / (20f * lifeModifier);
            if (t <= 0.3f) return t / 0.3f;
            if (t <= 1.5f) return 1;
            return Math.max(0, 1f - (t - 1.5f) / 0.5f);
        }
        public int visibleTicks() { return Math.min(lifetimeTicks, (int) Math.ceil(40f * lifeModifier)); }
    }

    record Slash(Vec3 position, float xRot, float yRot, float scale, int direction, int lifetimeTicks)
            implements SkillVfxState {}

    record DistortionRing(Vec3 position, float xRot, float yRot, int ownerEntityId, int lifetimeTicks)
            implements SkillVfxState {}

    /** Immutable world-space cut geometry shared by server execution and client presentation. */
    record DimensionCut(Vec3 position, Vec3 origin, Vec3 across, int lifetimeTicks) implements SkillVfxState {
        public DimensionCut {
            if (position == null || origin == null || across == null
                    || !Double.isFinite(position.lengthSqr()) || !Double.isFinite(origin.lengthSqr())
                    || !Double.isFinite(across.lengthSqr()) || across.lengthSqr() < 1.0e-8
                    || origin.distanceToSqr(position) > 512 * 512 || lifetimeTicks < 4 || lifetimeTicks > 40) {
                throw new IllegalArgumentException("Invalid dimensional cut visual");
            }
            across = across.normalize();
            var forward = position.subtract(origin).normalize();
            if (Math.abs(forward.dot(across)) > .001) throw new IllegalArgumentException("Cut axes must be perpendicular");
        }
    }

    record Beam(Vec3 position, float xRot, float yRot, float length, float scale, float sideOffset,
                int chargeTicks, int delayTicks, int remainingTicks, int flags,
                float reflectionDistance, float returnLength, Vec3 returnDirection, float tickRate)
            implements SkillVfxState {
        public boolean fired() { return (flags & 1) != 0; }
        public boolean continuous() { return (flags & 2) != 0; }
        public boolean held() { return (flags & 4) != 0; }
        public boolean reflected() { return (flags & 8) != 0; }
    }

    record Plasma(Vec3 position, Vec3 chargeOrigin, Vec3 target, float progress,
                  float speed, int launchDelay, boolean launched, float tickRate, float chargeRate, float launchScale)
            implements SkillVfxState {
        public Plasma(Vec3 position, Vec3 chargeOrigin, Vec3 target, float progress,
                      float speed, int launchDelay, boolean launched, float tickRate, float chargeRate) {
            this(position, chargeOrigin, target, progress, speed, launchDelay, launched, tickRate,
                    chargeRate, PlasmaChargeVisuals.formation(progress));
        }

        /** Samples from the authoritative snapshot, including before launch and during its delay. */
        public Vec3 positionAt(float elapsedTicks) {
            if (!launched) return position;
            var delta = target.subtract(position);
            double distance = delta.length();
            double travel = Math.max(0, elapsedTicks * tickRate - launchDelay) * speed;
            return distance < 1.0e-6 ? target
                    : position.add(delta.scale(Math.min(1, travel / distance)));
        }
    }

    record Burst(Vec3 position, Vec3 direction, float radius, float intensity,
                 int lifetimeTicks, boolean plasmaImpact) implements SkillVfxState {}

    /** Hiding a subscription allows subsequent snapshots; termination does not. */
    record End(Vec3 position, boolean hidden) implements SkillVfxState {}
}
