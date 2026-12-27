package org.academy.addon.registry;

import org.academy.api.common.ability.AbilityExtensions;
import net.minecraft.resources.ResourceLocation;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.AbilityFactorProfile;
import org.academy.api.common.ability.SkillProficiencyProfile;
import org.academy.api.common.ability.SkillProficiencyProfiles;

import java.util.Map;

import static org.academy.api.common.ability.SkillProficiencyProfile.CostKind.*;

public final class AddonAbilityProfiles {
    public static final String AUTO_REPAIR = "darkmatter_shaping.auto_repair";
    public static final String DARKMATTER = "darkmatter";
    public static final String MENTALOUT = "mentalout";
    public static final ResourceLocation DARKMATTER_STATE = AcademyCraft.academy("darkmatter_state");
    public static final AbilityFactorProfile MATTER_PROFILE = new AbilityFactorProfile(5, 1, 3, 0, 3);
    public static final AbilityFactorProfile CONTROL_PROFILE = new AbilityFactorProfile(4, 1, 1, 1, 5);
    private static final Map<String, String> CUSTOM = Map.ofEntries(
            Map.entry("pain_suppression", "fixed resistance, maintenance and final-damage cost have no proficiency scaling"),
            Map.entry("darkmatter_generation", "server-authoritative MP/CP ledger implements its milestones"),
            Map.entry("darkmatter_shaping", "MP cost, integrity lifetime and gamma shaping are resolved together"),
            Map.entry("darkmatter_phase_tuning", "server phase-point cadence implements its milestones"),
            Map.entry("darkmatter_disassemble", "MP cost, phase targeting and gamma field are resolved together"),
            Map.entry("darkmatter_cut", "MP cost, mark and mirror slash are resolved together"),
            Map.entry("darkmatter_interference", "continuous MP cadence, exposure and gamma blades are resolved together"),
            Map.entry("darkmatter_repair", "productive MP consumption and repair target counts are resolved together"),
            Map.entry("darkmatter_creation", "blueprint investment, reservation and module values are resolved together"),
            Map.entry("darkmatter_six_wings", "dynamic CP maintenance and gamma multipliers are resolved together"),
            Map.entry("wide_area_interference", "adapter-backed group orders reserve their proficiency tiers for future commands")
    );

    private AddonAbilityProfiles() {
    }

    public static void register() {
        AbilityExtensions.registerAdvancement(AcademyCraft.academy(DARKMATTER), 5);
        AbilityExtensions.registerAdvancement(AcademyCraft.academy(MENTALOUT), 5);
        AbilityExtensions.registerOption(AUTO_REPAIR);
        AbilityExtensions.registerDestructiveSkill(AcademyCraft.academy(AddonSkillNames.DARKMATTER_DISASSEMBLE));
        AbilityExtensions.registerAutomaticDamage(AcademyCraft.academy(AddonSkillNames.DARKMATTER_CREATION));
        var cast = SkillProficiencyProfile.builder().costs(CAST, 1f, .9f, .9f, .9f).build();
        var upkeep = SkillProficiencyProfile.builder().costs(MAINTENANCE, 1f, .9f, .9f, .9f).build();
        var dynamic = SkillProficiencyProfile.builder().costs(DYNAMIC, 1f, .9f, .8f, .8f).build();
        SkillProficiencyProfiles.register(Map.of(
                "mental_intrusion", upkeep,
                "mental_takeover", upkeep,
                "sensory_distortion", upkeep,
                "mental_intervention", cast,
                "target_misidentification", cast,
                "command_positioning", SkillProficiencyProfile.builder().costs(DYNAMIC, 1f, .9f, .9f, .9f).build(),
                "mental_stupor", dynamic,
                "impression_manipulation", dynamic,
                "mind_destruction", SkillProficiencyProfile.builder().costs(CAST, 1f, .9f, .8f, .7f).build()
        ), CUSTOM);
    }
}
