package org.academy.api.common.structure;

import static org.academy.AcademyCraft.STRUCTURES;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

public final class BlockStructureKinetics {
    public static final double MINIMUM_COLLISION_DAMAGE_SPEED = 0.35;
    private static final double HOLD_POSITION_GAIN = 0.22;
    private static final double HOLD_VELOCITY_DAMPING = 0.65;

    private BlockStructureKinetics() {
    }

    public static BlockStructureKineticHandle propel(
            BlockStructure structure,
            Entity controller,
            BlockStructureForceProvider forceProvider,
            BlockStructureKineticOptions options,
            BlockStructureImpactHandler impactHandler
    ) {
        return STRUCTURES.blocks().propel(structure, controller, forceProvider, options, impactHandler);
    }

    public static BlockStructureKineticHandle holdAt(
            BlockStructure structure,
            Entity controller,
            Vec3 targetPosition,
            BlockStructureKineticOptions options,
            BlockStructureImpactHandler impactHandler
    ) {
        Objects.requireNonNull(targetPosition, "targetPosition");
        Objects.requireNonNull(options, "options");
        if (!Double.isFinite(targetPosition.x)
                || !Double.isFinite(targetPosition.y)
                || !Double.isFinite(targetPosition.z)) {
            throw new IllegalArgumentException("targetPosition must be finite");
        }
        var holdingOptions = options.preventSettlementWhileActive()
                ? options
                : new BlockStructureKineticOptions(
                options.durationTicks(),
                options.maximumSpeed(),
                options.impactCooldownTicks(),
                options.gravityAfter(),
                true
        );
        return propel(
                structure,
                controller,
                (moving, unused) -> targetPosition.subtract(moving.position())
                        .scale(HOLD_POSITION_GAIN)
                        .subtract(moving.velocity().scale(HOLD_VELOCITY_DAMPING))
                        .scale(moving.mass()),
                holdingOptions,
                impactHandler
        );
    }

    public static BlockStructureKineticHandle launch(
            BlockStructure structure,
            Entity controller,
            Vec3 initialVelocity,
            BlockStructureKineticOptions options,
            BlockStructureImpactHandler entityImpactHandler,
            BlockStructureWorldImpactHandler worldImpactHandler
    ) {
        return STRUCTURES.blocks().launch(structure, controller, initialVelocity, options, entityImpactHandler, worldImpactHandler);
    }

    public static boolean isActive(BlockStructure structure) {
        return STRUCTURES.blocks().isActive(structure);
    }

    public static void stop(BlockStructure structure) {
        STRUCTURES.blocks().stop(structure);
    }

    public static float collisionDamage(int blockCount, double closingSpeed) {
        if (blockCount < 1 || !Double.isFinite(closingSpeed)
                || closingSpeed < MINIMUM_COLLISION_DAMAGE_SPEED) return 0.0f;
        return (float) Math.min(
                24.0,
                1.5 + 0.45 * Math.sqrt(blockCount) * closingSpeed
        );
    }

    public static double collisionKnockback(int blockCount, double closingSpeed) {
        if (blockCount < 1 || !Double.isFinite(closingSpeed)
                || closingSpeed < MINIMUM_COLLISION_DAMAGE_SPEED) return 0.0;
        return Math.min(
                2.4,
                0.25 + 0.35 * closingSpeed + 0.02 * Math.sqrt(blockCount)
        );
    }
}
