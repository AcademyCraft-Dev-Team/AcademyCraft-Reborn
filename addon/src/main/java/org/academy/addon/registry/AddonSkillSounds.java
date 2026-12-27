package org.academy.addon.registry;

import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.SkillSound;

public final class AddonSkillSounds {
    public static final SkillSound MENTAL_INTERVENTION_KEY = new SkillSound(AddonSoundEvents.MENTAL_REMOTE_CLICK);
    public static final SkillSound MENTAL_INTERVENTION_CLEAR = register("mental_intervention_clear");
    public static final SkillSound MENTAL_INTERVENTION_LINK = register("mental_intervention_link");

    public static final SkillSound TARGET_MISIDENTIFICATION_KEY = register("target_misidentification_key");
    public static final SkillSound TARGET_MISIDENTIFICATION_CLEAR = register("target_misidentification_clear");
    public static final SkillSound TARGET_MISIDENTIFICATION_INVERT = register("target_misidentification_invert");

    public static final SkillSound MENTAL_STUPOR_KEY = register("mental_stupor_key");
    public static final SkillSound MENTAL_STUPOR_CLEAR = register("mental_stupor_clear");
    public static final SkillSound MENTAL_STUPOR_STOP = register("mental_stupor_stop");

    public static final SkillSound IMPRESSION_MANIPULATION_KEY = register("impression_manipulation_key");
    public static final SkillSound IMPRESSION_MANIPULATION_CLEAR = register("impression_manipulation_clear");
    public static final SkillSound IMPRESSION_MANIPULATION_ALLY = register("impression_manipulation_ally");

    public static final SkillSound MENTAL_INTRUSION_KEY = register("mental_intrusion_key");
    public static final SkillSound MENTAL_INTRUSION_CLEAR = register("mental_intrusion_clear");
    public static final SkillSound MENTAL_INTRUSION_ENTER = new SkillSound(AddonSoundEvents.MENTAL_INTRUSION);
    public static final SkillSound MENTAL_INTRUSION_OBSERVE = register("mental_intrusion_observe");

    public static final SkillSound PAIN_SUPPRESSION_KEY = register("pain_suppression_key");
    public static final SkillSound PAIN_SUPPRESSION_CLEAR = register("pain_suppression_clear");
    public static final SkillSound PAIN_SUPPRESSION_ON = register("pain_suppression_on");
    public static final SkillSound PAIN_SUPPRESSION_CUSHION = new SkillSound(AddonSoundEvents.MENTAL_PAIN_BLOCK);

    public static final SkillSound MENTAL_TAKEOVER_KEY = register("mental_takeover_key");
    public static final SkillSound MENTAL_TAKEOVER_CLEAR = register("mental_takeover_clear");
    public static final SkillSound MENTAL_TAKEOVER_HIJACK = register("mental_takeover_hijack");
    public static final SkillSound MENTAL_TAKEOVER_ESCAPE = register("mental_takeover_escape");

    public static final SkillSound SENSORY_DISTORTION_KEY = register("sensory_distortion_key");
    public static final SkillSound SENSORY_DISTORTION_CLEAR = register("sensory_distortion_clear");
    public static final SkillSound SENSORY_DISTORTION_VEIL = new SkillSound(AddonSoundEvents.SENSORY_DISTORTION);

    public static final SkillSound COMMAND_POSITIONING_KEY = register("command_positioning_key");
    public static final SkillSound COMMAND_POSITIONING_MOVE = register("command_positioning_move");
    public static final SkillSound COMMAND_POSITIONING_FOLLOW = register("command_positioning_follow");

    public static final SkillSound MIND_DESTRUCTION_TRIGGER = new SkillSound(AddonSoundEvents.MENTAL_MIND_DESTRUCTION);
    public static final SkillSound MIND_DESTRUCTION_PRESSURE = register("mind_destruction_pressure");
    public static final SkillSound MIND_DESTRUCTION_PULSE = register("mind_destruction_pulse");
    public static final SkillSound MIND_DESTRUCTION_COLLAPSE = register("mind_destruction_collapse");
    public static final SkillSound MIND_DESTRUCTION_END = register("mind_destruction_end");

    public static final SkillSound WIDE_AREA_INTERFERENCE_OPEN = register("wide_area_interference_open");
    public static final SkillSound WIDE_AREA_INTERFERENCE_GRID = register("wide_area_interference_grid");
    public static final SkillSound WIDE_AREA_INTERFERENCE_SEND = register("wide_area_interference_send");
    public static final SkillSound WIDE_AREA_INTERFERENCE_CLOSE = register("wide_area_interference_close");

    public static final SkillSound DARKMATTER_GENERATION_START = new SkillSound(AddonSoundEvents.DARKMATTER_GENERATE);
    public static final SkillSound DARKMATTER_GENERATION_CREATE = register("darkmatter_generation_create");
    public static final SkillSound DARKMATTER_GENERATION_ERASE = register("darkmatter_generation_erase");
    public static final SkillSound DARKMATTER_GENERATION_CLOSE = register("darkmatter_generation_close");

    public static final SkillSound DARKMATTER_SHAPING_OPEN = register("darkmatter_shaping_open");
    public static final SkillSound DARKMATTER_SHAPING_SET = register("darkmatter_shaping_set");
    public static final SkillSound DARKMATTER_SHAPING_MATERIAL = register("darkmatter_shaping_material");

    public static final SkillSound DARKMATTER_PHASE_TUNING_ALPHA = register("darkmatter_phase_tuning_alpha");
    public static final SkillSound DARKMATTER_PHASE_TUNING_BETA = register("darkmatter_phase_tuning_beta");
    public static final SkillSound DARKMATTER_PHASE_TUNING_TURN = register("darkmatter_phase_tuning_turn");
    public static final SkillSound DARKMATTER_PHASE_TUNING_SET = new SkillSound(AddonSoundEvents.DARKMATTER_PHASE_TUNE);

    public static final SkillSound DARKMATTER_DISASSEMBLE_RAY = new SkillSound(AddonSoundEvents.DARKMATTER_DISASSEMBLE);
    public static final SkillSound DARKMATTER_DISASSEMBLE_SPHERE = register("darkmatter_disassemble_sphere");
    public static final SkillSound DARKMATTER_DISASSEMBLE_RECOVER = register("darkmatter_disassemble_recover");

    public static final SkillSound DARKMATTER_CUT_ALPHA = new SkillSound(AddonSoundEvents.DARKMATTER_CUT);
    public static final SkillSound DARKMATTER_CUT_BETA = register("darkmatter_cut_beta");
    public static final SkillSound DARKMATTER_CUT_BURST = register("darkmatter_cut_burst");

    public static final SkillSound DARKMATTER_INTERFERENCE_OPEN = register("darkmatter_interference_open");
    public static final SkillSound DARKMATTER_INTERFERENCE_WIND = register("darkmatter_interference_wind");
    public static final SkillSound DARKMATTER_INTERFERENCE_EDGE = register("darkmatter_interference_edge");
    public static final SkillSound DARKMATTER_INTERFERENCE_VEIL = register("darkmatter_interference_veil");
    public static final SkillSound DARKMATTER_INTERFERENCE_PULSE = register("darkmatter_interference_pulse");
    public static final SkillSound DARKMATTER_INTERFERENCE_BURST = register("darkmatter_interference_burst");
    public static final SkillSound DARKMATTER_INTERFERENCE_END = register("darkmatter_interference_end");

    public static final SkillSound DARKMATTER_REPAIR_ON = register("darkmatter_repair_on");
    public static final SkillSound DARKMATTER_REPAIR_FIX = register("darkmatter_repair_fix");
    public static final SkillSound DARKMATTER_REPAIR_HEAL = register("darkmatter_repair_heal");
    public static final SkillSound DARKMATTER_REPAIR_CLEAN = register("darkmatter_repair_clean");
    public static final SkillSound DARKMATTER_REPAIR_END = register("darkmatter_repair_end");

    public static final SkillSound DARKMATTER_CREATION_BLUEPRINT = register("darkmatter_creation_blueprint");
    public static final SkillSound DARKMATTER_CREATION_BUILD = register("darkmatter_creation_build");
    public static final SkillSound DARKMATTER_CREATION_SPAWN = register("darkmatter_creation_spawn");

    public static final SkillSound DARKMATTER_SIX_WINGS_OPEN = new SkillSound(AddonSoundEvents.DARKMATTER_WINGS);
    public static final SkillSound DARKMATTER_SIX_WINGS_FLY = register("darkmatter_six_wings_fly");
    public static final SkillSound DARKMATTER_SIX_WINGS_FOLD = register("darkmatter_six_wings_fold");

    private AddonSkillSounds() {
    }

    private static SkillSound register(String path) {
        return new SkillSound(AddonSoundEvents.SOUND_EVENTS.register(path,
                () -> SoundEvent.createVariableRangeEvent(AcademyCraft.academy(path))));
    }

    public static void register(IEventBus bus) {
        AddonSoundEvents.SOUND_EVENTS.register(bus);
    }
}
