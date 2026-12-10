package org.academy.internal.common.erosion;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

public final class ProjectileClearance {
    private ProjectileClearance() {}

    public static double radius(Entity projectile) {
        // Arrow entity bounds include the length of the shaft. Its transverse section is much smaller.
        return projectile instanceof AbstractArrow ? 1.0 / 32.0 : projectile.getBbWidth() * .5;
    }

    static Vec3 normalized(double radius, Vec3 size) {
        return new Vec3(radius / size.x, radius / size.y, radius / size.z);
    }
}
