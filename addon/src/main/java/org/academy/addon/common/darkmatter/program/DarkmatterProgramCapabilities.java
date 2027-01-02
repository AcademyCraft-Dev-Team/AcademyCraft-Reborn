package org.academy.addon.common.darkmatter.program;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.addon.registry.AddonSkillNames;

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
