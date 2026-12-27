package org.academy.addon.common.darkmatter.program;

import org.academy.addon.registry.AddonSkillNames;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;

public final class DarkmatterProgramCapabilities {
    public static final ResourceLocation DISASSEMBLE =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_DISASSEMBLE);
    public static final ResourceLocation DARKMATTER_CUT =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_CUT);
    public static final ResourceLocation CREATE_BEETLE =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_CREATION);

    private DarkmatterProgramCapabilities() {
    }
}
