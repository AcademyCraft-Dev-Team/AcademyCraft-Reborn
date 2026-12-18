package org.academy.internal.common.ability.aeromanip.program;

import net.minecraft.resources.Identifier;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.SkillNames;

public final class AeromanipProgramCapabilities {
    public static final Identifier AIRFLOW_PUSH =
            AcademyCraft.academy(SkillNames.PNEUMATIC_GRASP);
    public static final Identifier CONVERGING_AIRFLOW = AIRFLOW_PUSH;
    public static final Identifier LAMINAR_CUT =
            AcademyCraft.academy(SkillNames.LAMINAR_CUTTER);
    public static final Identifier HIGH_SPEED_JET =
            AcademyCraft.academy(SkillNames.HIGH_SPEED_JET);
    public static final Identifier STRUCTURE = HIGH_SPEED_JET;

    private AeromanipProgramCapabilities() {
    }
}
