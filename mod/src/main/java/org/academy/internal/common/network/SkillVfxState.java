package org.academy.internal.common.network;

import net.minecraft.world.phys.Vec3;
import org.academy.internal.common.ability.accelerator.PlasmaChargeVisuals;

import java.util.Optional;
import java.util.UUID;

public sealed interface SkillVfxState {
    Vec3 position();

    default boolean oneShot() {
        return this instanceof Burst || this instanceof Smoke || this instanceof Slash
                || this instanceof DistortionRing || this instanceof DimensionCut;
    }

    record DimensionCut(Vec3 position, Vec3 origin, Vec3 across, int lifetimeTicks) implements SkillVfxState {
    }

    record Smoke(Vec3 position, float size, float lifeModifier, int frame, int lifetimeTicks) implements SkillVfxState {
        public float alphaAt(float ageTicks) {
            if (ageTicks < 0 || ageTicks >= lifetimeTicks) return 0;
            var t = ageTicks / (20f * lifeModifier);
            if (t <= 0.3f) return t / 0.3f;
            if (t <= 1.5f) return 1;
            return Math.max(0, 1f - (t - 1.5f) / 0.5f);
        }

        public int visibleTicks() {
            return Math.min(lifetimeTicks, (int) Math.ceil(40f * lifeModifier));
        }
    }

    record Slash(Vec3 position, float xRot, float yRot, float scale, int direction, int lifetimeTicks)
            implements SkillVfxState {
    }

    record DistortionRing(Vec3 position, float xRot, float yRot, int ownerEntityId, int lifetimeTicks)
            implements SkillVfxState {
    }

    record BeamAnchor(UUID owner, float forward, float drop, float side, float focusDistance) {
    }

    record Beam(Vec3 position, float xRot, float yRot, float length, float scale, float sideOffset,
                int chargeTicks, int delayTicks, int remainingTicks, int flags,
                float reflectionDistance, float returnLength, Vec3 returnDirection, float tickRate,
                int ownerEntityId, int orbitIndex, int orbitCount, Optional<BeamAnchor> anchor)
            implements SkillVfxState {
        public Beam(Vec3 position, float xRot, float yRot, float length, float scale, float sideOffset,
                    int chargeTicks, int delayTicks, int remainingTicks, int flags,
                    float reflectionDistance, float returnLength, Vec3 returnDirection, float tickRate,
                    int ownerEntityId, int orbitIndex, int orbitCount) {
            this(position, xRot, yRot, length, scale, sideOffset, chargeTicks, delayTicks, remainingTicks,
                    flags, reflectionDistance, returnLength, returnDirection, tickRate,
                    ownerEntityId, orbitIndex, orbitCount, Optional.empty());
        }

        public Beam {
            if (anchor.isPresent() && (flags & (2 | 16)) != 2) {
                throw new IllegalArgumentException("Only continuous non-orbit beams can follow a hand");
            }
        }

        public boolean fired() {
            return (flags & 1) != 0;
        }

        public boolean continuous() {
            return (flags & 2) != 0;
        }

        public boolean held() {
            return (flags & 4) != 0;
        }

        public boolean reflected() {
            return (flags & 8) != 0;
        }

        public boolean attached() {
            return (flags & 16) != 0;
        }
    }

    record Plasma(Vec3 position, Vec3 chargeOrigin, Vec3 target, float progress,
                  float speed, int launchDelay, boolean launched, float tickRate, float chargeRate, float launchScale)
            implements SkillVfxState {
        public Plasma(Vec3 position, Vec3 chargeOrigin, Vec3 target, float progress,
                      float speed, int launchDelay, boolean launched, float tickRate, float chargeRate) {
            this(position, chargeOrigin, target, progress, speed, launchDelay, launched, tickRate,
                    chargeRate, PlasmaChargeVisuals.formation(progress));
        }

        public Vec3 positionAt(float elapsedTicks) {
            if (!launched) return position;
            var delta = target.subtract(position);
            var distance = delta.length();
            double travel = Math.max(0, elapsedTicks * tickRate - launchDelay) * speed;
            return distance < 1.0e-6 ? target
                    : position.add(delta.scale(Math.min(1, travel / distance)));
        }
    }

    record Burst(Vec3 position, Vec3 direction, float radius, float intensity,
                 int lifetimeTicks, boolean plasmaImpact) implements SkillVfxState {
    }

    record End(Vec3 position, boolean hidden) implements SkillVfxState {
    }
}
