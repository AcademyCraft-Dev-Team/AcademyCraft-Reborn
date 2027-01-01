package org.academy.internal.client.render.vfx;

import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorRedirectKind;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorVisualStyle;
import org.academy.internal.common.network.SpawnVfxGraphPacket;

import java.util.Map;

public final class VectorRedirectVfx {
    private VectorRedirectVfx() {
    }

    public static void spawn(Vec3 start, Vec3 direction, float length, float radius,
                             VectorRedirectKind kind, VectorVisualStyle style, long seed) {
        if (style == VectorVisualStyle.NONE || style == VectorVisualStyle.PROJECTILE || !Float.isFinite(radius)) return;
        boolean refraction = kind == VectorRedirectKind.REFRACTION;
        if (style == VectorVisualStyle.ARC) {
            SpawnVfxGraphPacket.Client.spawn(AcademyCraft.academy("vfxgraph/vector_redirect_arc"),
                    start, direction, 1, 0.35f, Map.of("length", length, "width", 0.0057f * Math.clamp(radius, 0.02f, 4f),
                            "spread", refraction ? 0.27f : 0.15f, "seed", (float) seed));
            return;
        }
        float width = Math.max(0.15f, radius * 2) * (refraction ? 0.65f : 1f);
        SpawnVfxGraphPacket.Client.spawn(AcademyCraft.academy("vfxgraph/vector_redirect_beam"),
                start, direction, 1, 0.35f, Map.of("length", length, "width_scale", width, "seed", (float) seed));
        SpawnVfxGraphPacket.Client.spawn(AcademyCraft.academy("vfxgraph/vector_redirect_muzzle"),
                start, direction, 1, 0.35f, Map.of("width_scale", width, "seed", (float) seed));
    }
}
