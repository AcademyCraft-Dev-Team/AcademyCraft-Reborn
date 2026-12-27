package org.academy.api.common.ability.accelerator.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class AcceleratorProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation INCOMING_PROJECTILES = id("target/incoming_projectiles");
    public static final ResourceLocation OBSERVATION_INVERSE = id("logic/observation_inverse");
    public static final ResourceLocation VECTOR_REFLECTION = id("logic/vector_reflection");
    public static final ResourceLocation APPLY_VECTOR = id("action/apply_vector");
    public static final ResourceLocation REWRITE_MOTION = id("action/rewrite_motion");
    public static final ResourceLocation KINETIC_IMPACT = id("action/kinetic_impact");
    public static final ResourceLocation KINETIC_SHOCKWAVE = id("action/kinetic_shockwave");
    public static final ResourceLocation REDIRECT_PROJECTILE = id("action/redirect_projectile");
    public static final ResourceLocation SEPARATE_ENTITY = id("action/separate_entity");
    public static final ResourceLocation WING_SWEEP = id("action/wing_sweep");
    public static final ResourceLocation WING_DASH = id("action/wing_dash");
    public static final ResourceLocation GUARD_ENTITY = id("action/guard_entity");
    public static final ResourceLocation DISPLACE_TARGET = id("action/displace_target");
    public static final ResourceLocation STRUCTURE_EXTRACT = id("action/structure/extract");
    public static final ResourceLocation STRUCTURE_CONTROL = id("action/structure/control");
    public static final ResourceLocation STRUCTURE_MOVE = id("action/structure/move");
    public static final ResourceLocation STRUCTURE_ROTATE = id("action/structure/rotate");
    public static final ResourceLocation STRUCTURE_MOVE_GROUP = id("action/structure/move_group");
    public static final ResourceLocation STRUCTURE_ROTATE_GROUP = id("action/structure/rotate_group");
    public static final ResourceLocation STRUCTURE_RESET_GROUP = id("action/structure/reset_group");
    public static final ResourceLocation STRUCTURE_SPIN_GROUP = id("action/structure/spin_group");
    public static final ResourceLocation STRUCTURE_RESET_ORIENTATION = id("action/structure/reset_orientation");
    public static final ResourceLocation STRUCTURE_SPIN = id("action/structure/spin");
    public static final ResourceLocation STRUCTURE_LAUNCH = id("action/structure/launch");
    public static final ResourceLocation STRUCTURE_RELEASE = id("action/structure/release");
    public static final ResourceLocation STRUCTURE_STATICIZE = id("action/structure/staticize");

    private AcceleratorProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/accelerator/" + path);
    }
}
