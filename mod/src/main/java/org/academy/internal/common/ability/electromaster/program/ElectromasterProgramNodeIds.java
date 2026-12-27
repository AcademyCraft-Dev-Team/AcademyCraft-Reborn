package org.academy.internal.common.ability.electromaster.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class ElectromasterProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation CHARGEABLE_BLOCKS = id("target/chargeable_blocks");
    public static final ResourceLocation MAGNETIC_ENTITIES = id("target/magnetic_entities");
    public static final ResourceLocation ENERGY_DETECTION = id("logic/energy_detection");
    public static final ResourceLocation ENERGY_LEVEL = id("query/energy_level");
    public static final ResourceLocation REDSTONE_DETECTION = id("logic/redstone_detection");
    public static final ResourceLocation ARC_DISCHARGE = id("action/arc_discharge");
    public static final ResourceLocation CHAIN_DISCHARGE = id("action/chain_discharge");
    public static final ResourceLocation MAGNETIC_MOVE = id("action/magnetic_move");
    public static final ResourceLocation CURRENT_RECHARGE = id("action/current_recharge");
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

    private ElectromasterProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/electromaster/" + path);
    }
}
