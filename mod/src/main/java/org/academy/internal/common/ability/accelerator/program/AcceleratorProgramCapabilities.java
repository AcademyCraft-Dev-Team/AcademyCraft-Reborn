package org.academy.internal.common.ability.accelerator.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.SkillNames;

public final class AcceleratorProgramCapabilities {
    public static final ResourceLocation APPLY_VECTOR =
            AcademyCraft.academy(SkillNames.VECTOR_ACCEL);
    public static final ResourceLocation REWRITE_MOTION = APPLY_VECTOR;
    public static final ResourceLocation KINETIC_IMPACT =
            AcademyCraft.academy(SkillNames.KINETIC_ENERGY_APPLIED);
    public static final ResourceLocation KINETIC_SHOCKWAVE = KINETIC_IMPACT;
    public static final ResourceLocation REDIRECT_PROJECTILE =
            AcademyCraft.academy(SkillNames.VECTOR_REFLECTION);
    public static final ResourceLocation SEPARATE_ENTITY =
            AcademyCraft.academy(SkillNames.CROSSING_THE_ABYSS);
    public static final ResourceLocation WHITE_WING = AcademyCraft.academy(SkillNames.WHITE_WING);
    public static final ResourceLocation STRUCTURE =
            AcademyCraft.academy(SkillNames.KINETIC_THROW);

    private AcceleratorProgramCapabilities() {
    }
}
