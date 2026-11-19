package org.academy.internal.common.ability.meltdowner.program;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;

/**
 * Stable identifiers for Meltdowner program nodes.
 */
public final class MeltdownerProgramNodeIds {
    public static final Identifier CASTER = id("target/caster");
    public static final Identifier LOOK_TARGET = id("target/look_target");
    public static final Identifier SPATIAL_ADDRESS = id("target/spatial_address");
    public static final Identifier ELECTRON_BEAM = id("action/electron_beam");
    public static final Identifier ELECTRON_FAN = id("action/electron_fan");
    public static final Identifier MINING_BEAM = id("action/mining_beam");
    public static final Identifier ATOMIC_JET = id("action/atomic_jet");
    public static final Identifier DIMENSION_CUT = id("action/dimension_cut");
    public static final Identifier ENTITY_TRANSFER = id("action/entity_transfer");
    public static final Identifier BLOCK_TRANSFER = id("action/block_transfer");

    private MeltdownerProgramNodeIds() {
    }

    private static Identifier id(String path) {
        return AcademyCraft.academy("program/meltdowner/" + path);
    }
}
