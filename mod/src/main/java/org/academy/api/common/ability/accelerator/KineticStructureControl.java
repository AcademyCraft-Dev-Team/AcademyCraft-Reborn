package org.academy.api.common.ability.accelerator;

import net.minecraft.world.phys.Vec3;
import org.academy.api.common.structure.StructurePhysicsControl;
import org.academy.api.common.structure.StructureTraction;

public final class KineticStructureControl {

    public static final int BASE_MASS_BUDGET = 128;

    private static final double REFERENCE_MASS = 2.25;

    public static final double GRAVITY = 9.81;

    private KineticStructureControl() {
    }

    public static int massBudget(int tier) {
        return BASE_MASS_BUDGET << Math.clamp(tier, 0, 2);
    }

    public static StructureTraction.Settings settings(double totalMass, int tier, int milestone, double range) {
        requireMass(totalMass);
        int level = Math.clamp(tier, 0, 2);
        double responseScale = Math.max(1, totalMass / REFERENCE_MASS);
        return new StructureTraction.Settings(range, massBudget(level),
                Math.min(StructurePhysicsControl.MAX_GAIN, responseScale * (milestone >= 2 ? 144 : 120)),
                Math.min(StructurePhysicsControl.MAX_GAIN, responseScale * 36),
                Math.min(2000 << level, 1000 * responseScale), 20);
    }

    public static Vec3 gravityCompensatedTarget(Vec3 target, double mass, double stiffness) {
        requireMass(mass);
        if (!Double.isFinite(stiffness) || stiffness <= 0.0) {
            throw new IllegalArgumentException("Hover stiffness must be finite and positive");
        }
        return target.add(0.0, mass * GRAVITY / stiffness, 0.0);
    }

    private static void requireMass(double value) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("Body mass must be finite and positive");
        }
    }
}
