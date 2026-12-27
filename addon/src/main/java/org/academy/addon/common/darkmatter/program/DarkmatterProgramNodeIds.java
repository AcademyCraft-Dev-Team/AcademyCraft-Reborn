package org.academy.addon.common.darkmatter.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class DarkmatterProgramNodeIds {
    public static final ResourceLocation CASTER = id("target/caster");
    public static final ResourceLocation LOOK_TARGET = id("target/look_target");
    public static final ResourceLocation PHASE_STATE = id("query/phase_state");
    public static final ResourceLocation DISASSEMBLE = id("action/disassemble");
    public static final ResourceLocation DARKMATTER_CUT = id("action/darkmatter_cut");
    public static final ResourceLocation DARKMATTER_INTERFERENCE = id("action/darkmatter_interference");
    public static final ResourceLocation CREATE_BEETLE = id("action/create_beetle");

    private DarkmatterProgramNodeIds() {
    }

    private static ResourceLocation id(String path) {
        return AcademyCraft.academy("program/darkmatter/" + path);
    }
}
