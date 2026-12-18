package org.academy.addon.common.darkmatter.program;

import org.academy.addon.registry.AddonSkillNames;
import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;

public final class DarkmatterProgramCapabilities {
    public static final Identifier DISASSEMBLE =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_DISASSEMBLE);
    public static final Identifier DARKMATTER_CUT =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_CUT);
    public static final Identifier CREATE_BEETLE =
            AcademyCraft.academy(AddonSkillNames.DARKMATTER_CREATION);

    private DarkmatterProgramCapabilities() {
    }
}
