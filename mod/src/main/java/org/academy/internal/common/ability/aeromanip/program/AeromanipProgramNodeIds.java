package org.academy.internal.common.ability.aeromanip.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class AeromanipProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation AIRFLOW_PUSH = id("action/airflow_push");
    public static final ResourceLocation CONVERGING_AIRFLOW = id("action/converging_airflow");
    public static final ResourceLocation LAMINAR_CUT = id("action/laminar_cut");
    public static final ResourceLocation VORTEX_PULL = id("action/vortex_pull");
    public static final ResourceLocation ADIABATIC_COMPRESSION = id("action/adiabatic_compression");
    public static final ResourceLocation PLACE_TEMPORARY_JET_NOZZLE =
            id("action/place_temporary_jet_nozzle");
    public static final ResourceLocation FIRE_JETS = id("action/fire_jets");
    public static final ResourceLocation OWNED_JET_NOZZLE_COUNT =
            id("query/owned_jet_nozzle_count");
    public static final ResourceLocation LAUNCH_BLOCK_STRUCTURE =
            id("action/launch_block_structure");
    public static final ResourceLocation STRUCTURE_EXTRACT = id("action/structure/extract");
    public static final ResourceLocation STRUCTURE_EXTRACT_LEGACY = id("action/structure/extract_legacy");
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

    private AeromanipProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/aeromanip/" + path);
    }
}
