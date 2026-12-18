package org.academy.addon.registry;

import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterGeneration;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.addon.common.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterRepair;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.common.mentalout.skills.lv1.MentalIntervention;
import org.academy.addon.common.mentalout.skills.lv1.MentalIntrusion;
import org.academy.addon.common.mentalout.skills.lv1.TargetMisidentification;
import org.academy.addon.common.mentalout.skills.lv2.MentalStupor;
import org.academy.addon.common.mentalout.skills.lv2.SensoryDistortion;
import org.academy.addon.common.mentalout.skills.lv3.CommandPositioning;
import org.academy.addon.common.mentalout.skills.lv3.ImpressionManipulation;
import org.academy.addon.common.mentalout.skills.lv4.MentalTakeover;
import org.academy.addon.common.mentalout.skills.lv4.PainSuppression;
import org.academy.addon.common.mentalout.skills.lv5.MindDestruction;
import org.academy.addon.common.mentalout.skills.lv5.WideAreaInterference;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.registries.Registries;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonSkills {
    public static final DeferredRegister<Skill> SKILLS =
            DeferredRegister.create(Registries.Keys.SKILLS, MOD_ID);

    public static final DeferredHolder<Skill, DarkmatterGeneration> DARKMATTER_GENERATION =
            SKILLS.register(AddonSkillNames.DARKMATTER_GENERATION, DarkmatterGeneration::new);
    public static final DeferredHolder<Skill, DarkmatterShaping> DARKMATTER_SHAPING =
            SKILLS.register(AddonSkillNames.DARKMATTER_SHAPING, DarkmatterShaping::new);
    public static final DeferredHolder<Skill, DarkmatterPhaseTuning> DARKMATTER_PHASE_TUNING =
            SKILLS.register(AddonSkillNames.DARKMATTER_PHASE_TUNING, DarkmatterPhaseTuning::new);
    public static final DeferredHolder<Skill, DarkmatterDisassemble> DARKMATTER_DISASSEMBLE =
            SKILLS.register(AddonSkillNames.DARKMATTER_DISASSEMBLE, DarkmatterDisassemble::new);
    public static final DeferredHolder<Skill, DarkmatterCut> DARKMATTER_CUT =
            SKILLS.register(AddonSkillNames.DARKMATTER_CUT, DarkmatterCut::new);
    public static final DeferredHolder<Skill, DarkmatterRadiation> DARKMATTER_RADIATION =
            SKILLS.register(AddonSkillNames.DARKMATTER_INTERFERENCE, DarkmatterRadiation::new);
    public static final DeferredHolder<Skill, DarkmatterRepair> DARKMATTER_REPAIR =
            SKILLS.register(AddonSkillNames.DARKMATTER_REPAIR, DarkmatterRepair::new);
    public static final DeferredHolder<Skill, DarkmatterCreation> DARKMATTER_CREATION =
            SKILLS.register(AddonSkillNames.DARKMATTER_CREATION, DarkmatterCreation::new);
    public static final DeferredHolder<Skill, DarkmatterSixWings> DARKMATTER_SIX_WINGS =
            SKILLS.register(AddonSkillNames.DARKMATTER_SIX_WINGS, DarkmatterSixWings::new);

    public static final DeferredHolder<Skill, MentalIntervention> MENTAL_INTERVENTION =
            SKILLS.register(AddonSkillNames.MENTAL_INTERVENTION, MentalIntervention::new);
    public static final DeferredHolder<Skill, TargetMisidentification> TARGET_MISIDENTIFICATION =
            SKILLS.register(AddonSkillNames.TARGET_MISIDENTIFICATION, TargetMisidentification::new);
    public static final DeferredHolder<Skill, MentalStupor> MENTAL_STUPOR =
            SKILLS.register(AddonSkillNames.MENTAL_STUPOR, MentalStupor::new);
    public static final DeferredHolder<Skill, ImpressionManipulation> IMPRESSION_MANIPULATION =
            SKILLS.register(AddonSkillNames.IMPRESSION_MANIPULATION, ImpressionManipulation::new);
    public static final DeferredHolder<Skill, MentalIntrusion> MENTAL_INTRUSION =
            SKILLS.register(AddonSkillNames.MENTAL_INTRUSION, MentalIntrusion::new);
    public static final DeferredHolder<Skill, PainSuppression> PAIN_SUPPRESSION =
            SKILLS.register(AddonSkillNames.PAIN_SUPPRESSION, PainSuppression::new);
    public static final DeferredHolder<Skill, MentalTakeover> MENTAL_TAKEOVER =
            SKILLS.register(AddonSkillNames.MENTAL_TAKEOVER, MentalTakeover::new);
    public static final DeferredHolder<Skill, SensoryDistortion> SENSORY_DISTORTION =
            SKILLS.register(AddonSkillNames.SENSORY_DISTORTION, SensoryDistortion::new);
    public static final DeferredHolder<Skill, CommandPositioning> COMMAND_POSITIONING =
            SKILLS.register(AddonSkillNames.COMMAND_POSITIONING, CommandPositioning::new);
    public static final DeferredHolder<Skill, MindDestruction> MIND_DESTRUCTION =
            SKILLS.register(AddonSkillNames.MIND_DESTRUCTION, MindDestruction::new);
    public static final DeferredHolder<Skill, WideAreaInterference> WIDE_AREA_INTERFERENCE =
            SKILLS.register(AddonSkillNames.WIDE_AREA_INTERFERENCE, WideAreaInterference::new);

    private AddonSkills() {
    }
}
