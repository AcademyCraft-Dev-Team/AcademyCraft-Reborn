package org.academy.internal.common.ability.meltdowner.program;

import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.SkillNames;

public final class MeltdownerProgramCapabilities {
    public static final ResourceLocation ELECTRON_BEAM =
            AcademyCraft.academy(SkillNames.SINGLE_HIGH_SPEED_ELECTRON_BEAM);
    public static final ResourceLocation ELECTRON_FAN = ELECTRON_BEAM;
    public static final ResourceLocation MINING_BEAM = AcademyCraft.academy(SkillNames.MINING_BEAM);
    public static final ResourceLocation ATOMIC_JET = AcademyCraft.academy(SkillNames.JET_STRIKE);
    public static final ResourceLocation ZERO_DIMENSION_POINT = AcademyCraft.academy(SkillNames.ZERO_DIMENSION_POINT);
    public static final ResourceLocation SPATIAL_TRANSFER = ZERO_DIMENSION_POINT;

    private MeltdownerProgramCapabilities() {
    }
}
