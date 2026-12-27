package org.academy.internal.common.ability.meltdowner.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class MeltdownerProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation SPATIAL_ADDRESS = id("target/spatial_address");
    public static final ResourceLocation ELECTRON_BEAM = id("action/electron_beam");
    public static final ResourceLocation ELECTRON_FAN = id("action/electron_fan");
    public static final ResourceLocation MINING_BEAM = id("action/mining_beam");
    public static final ResourceLocation ATOMIC_JET = id("action/atomic_jet");
    public static final ResourceLocation DIMENSION_CUT = id("action/dimension_cut");
    public static final ResourceLocation ENTITY_TRANSFER = id("action/entity_transfer");
    public static final ResourceLocation BLOCK_TRANSFER = id("action/block_transfer");

    private MeltdownerProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/meltdowner/" + path);
    }
}
