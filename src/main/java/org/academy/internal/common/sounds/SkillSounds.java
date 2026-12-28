package org.academy.internal.common.sounds;

import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import org.academy.AcademyCraft;
import org.academy.api.server.ability.SkillSound;

public final class SkillSounds {
    public static final SkillSound RAILGUN_COIN = new SkillSound(SoundEvents.COIN);
    public static final SkillSound RAILGUN_FAST = register("railgun_fast");
    public static final SkillSound RAILGUN_CHARGE = register("railgun_charge");
    public static final SkillSound RAILGUN_READY = register("railgun_ready");
    public static final SkillSound RAILGUN_HOLD = register("railgun_hold");
    public static final SkillSound RAILGUN_SHOT = new SkillSound(SoundEvents.RAILGUN);
    public static final SkillSound RAILGUN_HEAVY = register("railgun_heavy");
    public static final SkillSound RAILGUN_IMPACT = register("railgun_impact");
    public static final SkillSound RAILGUN_CANCEL = register("railgun_cancel");

    public static final SkillSound ARC_GENERATE_ZAP = new SkillSound(SoundEvents.ARC_WEAK);
    public static final SkillSound ARC_GENERATE_CHAIN = register("arc_generate_chain");
    public static final SkillSound ARC_GENERATE_OVERLOAD = register("arc_generate_overload");

    public static final SkillSound ELECTRICAL_CONTACT_ON = register("electrical_contact_on");
    public static final SkillSound ELECTRICAL_CONTACT_TOUCH = register("electrical_contact_touch");
    public static final SkillSound ELECTRICAL_CONTACT_COUNTER = register("electrical_contact_counter");
    public static final SkillSound ELECTRICAL_CONTACT_OFF = register("electrical_contact_off");

    public static final SkillSound THUNDER_LANCE_BOLT = register("thunder_lance_bolt");
    public static final SkillSound THUNDER_LANCE_BRANCH = register("thunder_lance_branch");

    public static final SkillSound LIGHTNING_NOVA_OUT = register("lightning_nova_out");
    public static final SkillSound LIGHTNING_NOVA_FIELD = register("lightning_nova_field");
    public static final SkillSound LIGHTNING_NOVA_HIT = register("lightning_nova_hit");
    public static final SkillSound LIGHTNING_NOVA_ECHO = register("lightning_nova_echo");

    public static final SkillSound MAGNET_MANIPULATION_START = register("magnet_manipulation_start");
    public static final SkillSound MAGNET_MANIPULATION_FLOAT = new SkillSound(SoundEvents.MAGNET_MOVE_LOOP);
    public static final SkillSound MAGNET_MANIPULATION_PULL = register("magnet_manipulation_pull");
    public static final SkillSound MAGNET_MANIPULATION_LOCK = register("magnet_manipulation_lock");
    public static final SkillSound MAGNET_MANIPULATION_RELEASE = register("magnet_manipulation_release");

    public static final SkillSound MAGNETIC_WEAPON_DRAW = register("magnetic_weapon_draw");
    public static final SkillSound MAGNETIC_WEAPON_THROW = register("magnetic_weapon_throw");
    public static final SkillSound MAGNETIC_WEAPON_HIT = register("magnetic_weapon_hit");
    public static final SkillSound MAGNETIC_WEAPON_RETURN = register("magnetic_weapon_return");

    public static final SkillSound IRON_SAND_ARSENAL_WALL = register("iron_sand_arsenal_wall");
    public static final SkillSound IRON_SAND_ARSENAL_GUARD = register("iron_sand_arsenal_guard");
    public static final SkillSound IRON_SAND_ARSENAL_WHIP = register("iron_sand_arsenal_whip");
    public static final SkillSound IRON_SAND_ARSENAL_FORM = register("iron_sand_arsenal_form");
    public static final SkillSound IRON_SAND_ARSENAL_STORM = register("iron_sand_arsenal_storm");
    public static final SkillSound IRON_SAND_ARSENAL_CUT = register("iron_sand_arsenal_cut");
    public static final SkillSound IRON_SAND_ARSENAL_END = register("iron_sand_arsenal_end");

    public static final SkillSound CURRENT_RECHARGE_LINK = register("current_recharge_link");
    public static final SkillSound CURRENT_RECHARGE_POWER = register("current_recharge_power");
    public static final SkillSound CURRENT_RECHARGE_END = register("current_recharge_end");

    public static final SkillSound CURRENT_SYMBIOSIS_ON = register("current_symbiosis_on");
    public static final SkillSound CURRENT_SYMBIOSIS_OFF = register("current_symbiosis_off");

    public static final SkillSound BIOELECTRIC_OPERATION_ON = register("bioelectric_operation_on");
    public static final SkillSound BIOELECTRIC_OPERATION_OFF = register("bioelectric_operation_off");

    public static final SkillSound MINE_DETECT_SCAN = register("mine_detect_scan");
    public static final SkillSound MINE_DETECT_ORE = register("mine_detect_ore");
    public static final SkillSound MINE_DETECT_OFF = register("mine_detect_off");

    public static final SkillSound ELECTROMAGNETIC_SHIELD_START = register("electromagnetic_shield_start");
    public static final SkillSound ELECTROMAGNETIC_SHIELD_ABSORB = register("electromagnetic_shield_absorb");
    public static final SkillSound ELECTROMAGNETIC_SHIELD_BREAK = register("electromagnetic_shield_break");
    public static final SkillSound ELECTROMAGNETIC_SHIELD_OFF = register("electromagnetic_shield_off");

    public static final SkillSound BALL_LIGHTNING_SPAWN = register("ball_lightning_spawn");
    public static final SkillSound BALL_LIGHTNING_SEEK = register("ball_lightning_seek");
    public static final SkillSound BALL_LIGHTNING_BLAST = register("ball_lightning_blast");
    public static final SkillSound BALL_LIGHTNING_SPLIT = register("ball_lightning_split");
    public static final SkillSound BALL_LIGHTNING_SMALL = register("ball_lightning_small");

    public static final SkillSound THUNDERCLAP_BOLT = register("thunderclap_bolt");
    public static final SkillSound THUNDERCLAP_RING = register("thunderclap_ring");

    public static final SkillSound LIGHTNING_STORM_FRONT = register("lightning_storm_front");
    public static final SkillSound LIGHTNING_STORM_STRIKE1 = register("lightning_storm_strike1");
    public static final SkillSound LIGHTNING_STORM_STRIKE2 = register("lightning_storm_strike2");
    public static final SkillSound LIGHTNING_STORM_STRIKE3 = register("lightning_storm_strike3");
    public static final SkillSound LIGHTNING_STORM_TAIL = register("lightning_storm_tail");

    public static final SkillSound VECTOR_BLAST_CAST = new SkillSound(SoundEvents.VECTOR_BLAST);
    public static final SkillSound VECTOR_BLAST_HIT = register("vector_blast_hit");

    public static final SkillSound VECTOR_ACCEL_CHARGE = register("vector_accel_charge");
    public static final SkillSound VECTOR_ACCEL_GO = new SkillSound(SoundEvents.VECTOR_ACCEL);
    public static final SkillSound VECTOR_ACCEL_MAX = register("vector_accel_max");

    public static final SkillSound KINETIC_ENERGY_APPLIED_ON = register("kinetic_energy_applied_on");
    public static final SkillSound KINETIC_ENERGY_APPLIED_WAVE1 = new SkillSound(SoundEvents.KINETIC_SHOCKWAVE);
    public static final SkillSound KINETIC_ENERGY_APPLIED_WAVE2 = register("kinetic_energy_applied_wave2");
    public static final SkillSound KINETIC_ENERGY_APPLIED_WAVE3 = register("kinetic_energy_applied_wave3");
    public static final SkillSound KINETIC_ENERGY_APPLIED_OFF = register("kinetic_energy_applied_off");

    public static final SkillSound DIR_STRIKE_STOMP = new SkillSound(SoundEvents.DIR_STRIKE);
    public static final SkillSound DIR_STRIKE_AIR = register("dir_strike_air");
    public static final SkillSound DIR_STRIKE_SPREAD = register("dir_strike_spread");

    public static final SkillSound KINETIC_THROW_CHARGE = register("kinetic_throw_charge");
    public static final SkillSound KINETIC_THROW_TIER = register("kinetic_throw_tier");
    public static final SkillSound KINETIC_THROW_LIFT = new SkillSound(SoundEvents.KINETIC_THROW_LIFT);
    public static final SkillSound KINETIC_THROW_HOVER = register("kinetic_throw_hover");
    public static final SkillSound KINETIC_THROW_THROW = register("kinetic_throw_throw");
    public static final SkillSound KINETIC_THROW_TRAVEL = register("kinetic_throw_travel");
    public static final SkillSound KINETIC_THROW_SMASH = register("kinetic_throw_smash");

    public static final SkillSound REFLECTION_FILTER_MODE = register("reflection_filter_mode");
    public static final SkillSound REFLECTION_FILTER_APPLY = register("reflection_filter_apply");

    public static final SkillSound BLOODFLOW_REVERSE_TOUCH = register("bloodflow_reverse_touch");
    public static final SkillSound BLOODFLOW_REVERSE_HIT = new SkillSound(SoundEvents.BLOODFLOW_REVERSE);

    public static final SkillSound STORM_WING_OPEN = register("storm_wing_open");
    public static final SkillSound STORM_WING_FLY = register("storm_wing_fly");
    public static final SkillSound STORM_WING_BOOST = register("storm_wing_boost");
    public static final SkillSound STORM_WING_FOLD = register("storm_wing_fold");

    public static final SkillSound PLASMA_GENERATION_GATHER = register("plasma_generation_gather");
    public static final SkillSound PLASMA_GENERATION_GATHER_FAST = register("plasma_generation_gather_fast");
    public static final SkillSound PLASMA_GENERATION_BUILD = register("plasma_generation_build");
    public static final SkillSound PLASMA_GENERATION_TIER1 = register("plasma_generation_tier1");
    public static final SkillSound PLASMA_GENERATION_TIER2 = register("plasma_generation_tier2");
    public static final SkillSound PLASMA_GENERATION_TIER3 = register("plasma_generation_tier3");
    public static final SkillSound PLASMA_GENERATION_TIER4 = register("plasma_generation_tier4");
    public static final SkillSound PLASMA_GENERATION_TIER5 = register("plasma_generation_tier5");
    public static final SkillSound PLASMA_GENERATION_TIER6 = register("plasma_generation_tier6");
    public static final SkillSound PLASMA_GENERATION_LAUNCH = register("plasma_generation_launch");
    public static final SkillSound PLASMA_GENERATION_BURST = new SkillSound(SoundEvents.PLASMA_GENERATION_BOOM);
    public static final SkillSound PLASMA_GENERATION_ABORT = register("plasma_generation_abort");

    public static final SkillSound BLACK_WING_OPEN = register("black_wing_open");
    public static final SkillSound BLACK_WING_FLY = register("black_wing_fly");
    public static final SkillSound BLACK_WING_SLASH = new SkillSound(SoundEvents.WING_SLASH);
    public static final SkillSound BLACK_WING_END = register("black_wing_end");

    public static final SkillSound WHITE_WING_OPEN = register("white_wing_open");
    public static final SkillSound WHITE_WING_FLY = register("white_wing_fly");
    public static final SkillSound WHITE_WING_DASH = register("white_wing_dash");
    public static final SkillSound WHITE_WING_BLADES = register("white_wing_blades");
    public static final SkillSound WHITE_WING_GUARD = register("white_wing_guard");
    public static final SkillSound WHITE_WING_EXPIRE = register("white_wing_expire");

    public static final SkillSound PLATINUM_WING_OPEN = register("platinum_wing_open");
    public static final SkillSound PLATINUM_WING_SWING = register("platinum_wing_swing");
    public static final SkillSound PLATINUM_WING_EXECUTE = register("platinum_wing_execute");
    public static final SkillSound PLATINUM_WING_END = register("platinum_wing_end");

    public static final SkillSound CROSSING_THE_ABYSS_LOCK = register("crossing_the_abyss_lock");
    public static final SkillSound CROSSING_THE_ABYSS_SPLIT = new SkillSound(SoundEvents.CROSSING_THE_ABYSS);
    public static final SkillSound CROSSING_THE_ABYSS_FINISH = register("crossing_the_abyss_finish");
    public static final SkillSound CROSSING_THE_ABYSS_END = register("crossing_the_abyss_end");

    public static final SkillSound SINGLE_HIGH_SPEED_ELECTRON_BEAM_FORM = register("single_high_speed_electron_beam_form");
    public static final SkillSound SINGLE_HIGH_SPEED_ELECTRON_BEAM_FIRE = new SkillSound(SoundEvents.SINGLE_HIGH_SPEED_ELECTRON_BEAM);
    public static final SkillSound SINGLE_HIGH_SPEED_ELECTRON_BEAM_HIT = register("single_high_speed_electron_beam_hit");

    public static final SkillSound SCATTER_BOMB_CHARGE = new SkillSound(SoundEvents.SCATTER_BOMB_CHARGE);
    public static final SkillSound SCATTER_BOMB_NODE = register("scatter_bomb_node");
    public static final SkillSound SCATTER_BOMB_HOLD = register("scatter_bomb_hold");
    public static final SkillSound SCATTER_BOMB_SHOOT = register("scatter_bomb_shoot");
    public static final SkillSound SCATTER_BOMB_HIT = register("scatter_bomb_hit");
    public static final SkillSound SCATTER_BOMB_CANCEL = register("scatter_bomb_cancel");

    public static final SkillSound MINING_BEAM_ON = register("mining_beam_on");
    public static final SkillSound MINING_BEAM_LOOP = register("mining_beam_loop");
    public static final SkillSound MINING_BEAM_CHIP = register("mining_beam_chip");
    public static final SkillSound MINING_BEAM_STOP = register("mining_beam_stop");

    public static final SkillSound RADIATION_INTENSIFY_MARK = register("radiation_intensify_mark");
    public static final SkillSound RADIATION_INTENSIFY_BOOST = register("radiation_intensify_boost");

    public static final SkillSound LIGHT_SHIELD_OPEN = new SkillSound(SoundEvents.LIGHT_SHIELD_STARTUP);
    public static final SkillSound LIGHT_SHIELD_SUSTAIN = new SkillSound(SoundEvents.LIGHT_SHIELD_LOOP);
    public static final SkillSound LIGHT_SHIELD_REPEL = register("light_shield_repel");
    public static final SkillSound LIGHT_SHIELD_DEFLECT = register("light_shield_deflect");
    public static final SkillSound LIGHT_SHIELD_CLOSE = register("light_shield_close");

    public static final SkillSound CLOUDROOM_OPEN = register("cloudroom_open");
    public static final SkillSound CLOUDROOM_REVEAL = register("cloudroom_reveal");
    public static final SkillSound CLOUDROOM_CLOSE = register("cloudroom_close");

    public static final SkillSound JET_STRIKE_BOOST = register("jet_strike_boost");
    public static final SkillSound JET_STRIKE_LAND = register("jet_strike_land");

    public static final SkillSound PARTICLE_WAVE_CANNON_CHARGE = register("particle_wave_cannon_charge");
    public static final SkillSound PARTICLE_WAVE_CANNON_FIRE = register("particle_wave_cannon_fire");
    public static final SkillSound PARTICLE_WAVE_CANNON_STREAM = register("particle_wave_cannon_stream");
    public static final SkillSound PARTICLE_WAVE_CANNON_BURN = register("particle_wave_cannon_burn");
    public static final SkillSound PARTICLE_WAVE_CANNON_STOP = register("particle_wave_cannon_stop");
    public static final SkillSound PARTICLE_WAVE_CANNON_CANCEL = register("particle_wave_cannon_cancel");

    public static final SkillSound AUTO_CRUISE_BEAM_CANNON_DEPLOY = register("auto_cruise_beam_cannon_deploy");
    public static final SkillSound AUTO_CRUISE_BEAM_CANNON_LOCK = register("auto_cruise_beam_cannon_lock");
    public static final SkillSound AUTO_CRUISE_BEAM_CANNON_FIRE = register("auto_cruise_beam_cannon_fire");
    public static final SkillSound AUTO_CRUISE_BEAM_CANNON_STOP = register("auto_cruise_beam_cannon_stop");

    public static final SkillSound DISINTEGRATE_FIRE = register("disintegrate_fire");
    public static final SkillSound DISINTEGRATE_SPLIT = register("disintegrate_split");
    public static final SkillSound DISINTEGRATE_CHAIN = register("disintegrate_chain");

    public static final SkillSound ZERO_DIMENSION_POINT_SLICE = register("zero_dimension_point_slice");
    public static final SkillSound ZERO_DIMENSION_POINT_SEVER = register("zero_dimension_point_sever");
    public static final SkillSound ZERO_DIMENSION_POINT_MOVE = register("zero_dimension_point_move");

    public static final SkillSound THREATENING_TELEPORT_AIM = register("threatening_teleport_aim");
    public static final SkillSound THREATENING_TELEPORT_CANCEL = register("threatening_teleport_cancel");
    public static final SkillSound THREATENING_TELEPORT_INSERT = new SkillSound(SoundEvents.THREATENING_TELEPORT);
    public static final SkillSound THREATENING_TELEPORT_NAIL = register("threatening_teleport_nail");
    public static final SkillSound THREATENING_TELEPORT_MISS = register("threatening_teleport_miss");

    public static final SkillSound DISARM_CAST = register("disarm_cast");
    public static final SkillSound DISARM_DROP = register("disarm_drop");

    public static final SkillSound SPATIAL_SYNERGY_ON = register("spatial_synergy_on");
    public static final SkillSound SPATIAL_SYNERGY_CARRY = register("spatial_synergy_carry");
    public static final SkillSound SPATIAL_SYNERGY_OFF = register("spatial_synergy_off");

    public static final SkillSound SHACKLE_AIM = register("shackle_aim");
    public static final SkillSound SHACKLE_CANCEL = register("shackle_cancel");
    public static final SkillSound SHACKLE_BIND = register("shackle_bind");
    public static final SkillSound SHACKLE_HOLD = register("shackle_hold");
    public static final SkillSound SHACKLE_RELEASE = register("shackle_release");

    public static final SkillSound FLESH_RIPPING_AIM = register("flesh_ripping_aim");
    public static final SkillSound FLESH_RIPPING_CANCEL = register("flesh_ripping_cancel");
    public static final SkillSound FLESH_RIPPING_RIP = new SkillSound(SoundEvents.FLESH_RIPPING);
    public static final SkillSound FLESH_RIPPING_SEVER = register("flesh_ripping_sever");

    public static final SkillSound LOCATION_TELEPORT_SAVE = register("location_teleport_save");
    public static final SkillSound LOCATION_TELEPORT_JUMP = register("location_teleport_jump");
    public static final SkillSound LOCATION_TELEPORT_ARRIVE = register("location_teleport_arrive");

    public static final SkillSound QUICK_LOCATION_TELEPORT_QUICK = register("quick_location_teleport_quick");
    public static final SkillSound QUICK_LOCATION_TELEPORT_MASS = register("quick_location_teleport_mass");

    public static final SkillSound AREA_TELEPORT_SELECT_FIRST = register("area_teleport_select_first");
    public static final SkillSound AREA_TELEPORT_SELECT_SECOND = register("area_teleport_select_second");
    public static final SkillSound AREA_TELEPORT_SELECT_ANCHOR = register("area_teleport_select_anchor");
    public static final SkillSound AREA_TELEPORT_SELECT_MOVE = register("area_teleport_select_move");
    public static final SkillSound AREA_TELEPORT_SELECT_SWAP = register("area_teleport_select_swap");

    public static final SkillSound DEFENSIVE_TELEPORT_FRAME = register("defensive_teleport_frame");
    public static final SkillSound DEFENSIVE_TELEPORT_SWEEP = register("defensive_teleport_sweep");

    public static final SkillSound CHUNK_LEAP_MAP = register("chunk_leap_map");
    public static final SkillSound CHUNK_LEAP_SELECT = register("chunk_leap_select");
    public static final SkillSound CHUNK_LEAP_SWAP = register("chunk_leap_swap");
    public static final SkillSound CHUNK_LEAP_UNIT = register("chunk_leap_unit");

    public static final SkillSound SPACIAL_EXCISION_ON = register("spacial_excision_on");
    public static final SkillSound SPACIAL_EXCISION_TEAR = register("spacial_excision_tear");
    public static final SkillSound SPACIAL_EXCISION_RIFT = register("spacial_excision_rift");
    public static final SkillSound SPACIAL_EXCISION_PULSE = register("spacial_excision_pulse");
    public static final SkillSound SPACIAL_EXCISION_CLOSE = register("spacial_excision_close");

    public static final SkillSound SPACE_FOLDING_THEOREM_LEARN = register("space_folding_theorem_learn");

    public static final SkillSound AIRFLOW_JET_CHARGE = register("airflow_jet_charge");
    public static final SkillSound AIRFLOW_JET_HALF = register("airflow_jet_half");
    public static final SkillSound AIRFLOW_JET_FULL = register("airflow_jet_full");
    public static final SkillSound AIRFLOW_JET_PALM = new SkillSound(SoundEvents.AIRFLOW_JET);
    public static final SkillSound AIRFLOW_JET_JUMP = register("airflow_jet_jump");
    public static final SkillSound AIRFLOW_JET_REPEL = register("airflow_jet_repel");
    public static final SkillSound AIRFLOW_JET_THRUST = register("airflow_jet_thrust");
    public static final SkillSound AIRFLOW_JET_STOP = register("airflow_jet_stop");

    public static final SkillSound LAMINAR_BUFFER_CHARGE = register("laminar_buffer_charge");
    public static final SkillSound LAMINAR_BUFFER_HALF = register("laminar_buffer_half");
    public static final SkillSound LAMINAR_BUFFER_FULL = register("laminar_buffer_full");
    public static final SkillSound LAMINAR_BUFFER_FIELD = register("laminar_buffer_field");
    public static final SkillSound LAMINAR_BUFFER_HOVER = register("laminar_buffer_hover");
    public static final SkillSound LAMINAR_BUFFER_STAND = register("laminar_buffer_stand");
    public static final SkillSound LAMINAR_BUFFER_EXPIRE = register("laminar_buffer_expire");

    public static final SkillSound LAMINAR_CUTTER_CHARGE = register("laminar_cutter_charge");
    public static final SkillSound LAMINAR_CUTTER_HALF = register("laminar_cutter_half");
    public static final SkillSound LAMINAR_CUTTER_FULL = register("laminar_cutter_full");
    public static final SkillSound LAMINAR_CUTTER_NARROW = new SkillSound(SoundEvents.AIRFLOW_IMPACT);
    public static final SkillSound LAMINAR_CUTTER_WIDE = register("laminar_cutter_wide");
    public static final SkillSound LAMINAR_CUTTER_SHEAR = register("laminar_cutter_shear");
    public static final SkillSound LAMINAR_CUTTER_FRACTURE = register("laminar_cutter_fracture");

    public static final SkillSound REJECTING_WIND_CHARGE = register("rejecting_wind_charge");
    public static final SkillSound REJECTING_WIND_HALF = register("rejecting_wind_half");
    public static final SkillSound REJECTING_WIND_FULL = register("rejecting_wind_full");
    public static final SkillSound REJECTING_WIND_PULSE = register("rejecting_wind_pulse");
    public static final SkillSound REJECTING_WIND_LIFT = register("rejecting_wind_lift");
    public static final SkillSound REJECTING_WIND_WAVE = register("rejecting_wind_wave");

    public static final SkillSound TAILWIND_FIELD_CHARGE = register("tailwind_field_charge");
    public static final SkillSound TAILWIND_FIELD_HALF = register("tailwind_field_half");
    public static final SkillSound TAILWIND_FIELD_FULL = register("tailwind_field_full");
    public static final SkillSound TAILWIND_FIELD_LINE = new SkillSound(SoundEvents.AIRFLOW_FIELD);
    public static final SkillSound TAILWIND_FIELD_FOLLOW = register("tailwind_field_follow");
    public static final SkillSound TAILWIND_FIELD_RADIAL = register("tailwind_field_radial");
    public static final SkillSound TAILWIND_FIELD_CARRY = register("tailwind_field_carry");
    public static final SkillSound TAILWIND_FIELD_END = register("tailwind_field_end");

    public static final SkillSound VORTEX_PULL_CHARGE = register("vortex_pull_charge");
    public static final SkillSound VORTEX_PULL_HALF = register("vortex_pull_half");
    public static final SkillSound VORTEX_PULL_FULL = register("vortex_pull_full");
    public static final SkillSound VORTEX_PULL_PULL = register("vortex_pull_pull");
    public static final SkillSound VORTEX_PULL_FUNNEL = register("vortex_pull_funnel");
    public static final SkillSound VORTEX_PULL_STORM = register("vortex_pull_storm");
    public static final SkillSound VORTEX_PULL_SWIRL = register("vortex_pull_swirl");
    public static final SkillSound VORTEX_PULL_CLOSE = register("vortex_pull_close");

    public static final SkillSound HIGH_SPEED_JET_AIM = register("high_speed_jet_aim");
    public static final SkillSound HIGH_SPEED_JET_ATTACH = register("high_speed_jet_attach");
    public static final SkillSound HIGH_SPEED_JET_REMOVE = register("high_speed_jet_remove");
    public static final SkillSound HIGH_SPEED_JET_IGNITE = register("high_speed_jet_ignite");
    public static final SkillSound HIGH_SPEED_JET_LAUNCH = register("high_speed_jet_launch");

    public static final SkillSound FLOW_SENSE_OPEN = register("flow_sense_open");
    public static final SkillSound FLOW_SENSE_SENSE = register("flow_sense_sense");
    public static final SkillSound FLOW_SENSE_OFF = register("flow_sense_off");

    public static final SkillSound BREATHING_BUBBLE_OPEN = register("breathing_bubble_open");
    public static final SkillSound BREATHING_BUBBLE_AIR = register("breathing_bubble_air");
    public static final SkillSound BREATHING_BUBBLE_CLOSE = register("breathing_bubble_close");

    public static final SkillSound PNEUMATIC_GRASP_GRAB = register("pneumatic_grasp_grab");
    public static final SkillSound PNEUMATIC_GRASP_HOLD = register("pneumatic_grasp_hold");
    public static final SkillSound PNEUMATIC_GRASP_PUSH = register("pneumatic_grasp_push");
    public static final SkillSound PNEUMATIC_GRASP_LETGO = register("pneumatic_grasp_letgo");

    public static final SkillSound TURBULENT_CAVITATION_ON = register("turbulent_cavitation_on");
    public static final SkillSound TURBULENT_CAVITATION_POP = register("turbulent_cavitation_pop");
    public static final SkillSound TURBULENT_CAVITATION_WEAR = register("turbulent_cavitation_wear");
    public static final SkillSound TURBULENT_CAVITATION_BASH = register("turbulent_cavitation_bash");

    public static final SkillSound ATMOSPHERE_SHIELD_ON = register("atmosphere_shield_on");
    public static final SkillSound ATMOSPHERE_SHIELD_SOFT = register("atmosphere_shield_soft");
    public static final SkillSound ATMOSPHERE_SHIELD_STOP = register("atmosphere_shield_stop");
    public static final SkillSound ATMOSPHERE_SHIELD_DROP = register("atmosphere_shield_drop");
    public static final SkillSound ATMOSPHERE_SHIELD_OFF = register("atmosphere_shield_off");

    public static final SkillSound FLIGHT_LAUNCH = register("flight_launch");
    public static final SkillSound FLIGHT_FLY = register("flight_fly");
    public static final SkillSound FLIGHT_STOP = register("flight_stop");

    public static final SkillSound VACUUM_DOMAIN_OPEN = new SkillSound(SoundEvents.AIRFLOW_DOMAIN);
    public static final SkillSound VACUUM_DOMAIN_VACUUM = register("vacuum_domain_vacuum");
    public static final SkillSound VACUUM_DOMAIN_RETURN = register("vacuum_domain_return");

    public static final SkillSound ADIABATIC_COMPRESSION_START = register("adiabatic_compression_start");
    public static final SkillSound ADIABATIC_COMPRESSION_HEAT = register("adiabatic_compression_heat");
    public static final SkillSound ADIABATIC_COMPRESSION_LOW = register("adiabatic_compression_low");
    public static final SkillSound ADIABATIC_COMPRESSION_MID = register("adiabatic_compression_mid");
    public static final SkillSound ADIABATIC_COMPRESSION_HIGH = register("adiabatic_compression_high");
    public static final SkillSound ADIABATIC_COMPRESSION_END = register("adiabatic_compression_end");

    public static final SkillSound MENTAL_INTERVENTION_KEY = new SkillSound(SoundEvents.MENTAL_REMOTE_CLICK);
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
    public static final SkillSound MENTAL_INTRUSION_ENTER = new SkillSound(SoundEvents.MENTAL_INTRUSION);
    public static final SkillSound MENTAL_INTRUSION_OBSERVE = register("mental_intrusion_observe");

    public static final SkillSound PAIN_SUPPRESSION_KEY = register("pain_suppression_key");
    public static final SkillSound PAIN_SUPPRESSION_CLEAR = register("pain_suppression_clear");
    public static final SkillSound PAIN_SUPPRESSION_ON = register("pain_suppression_on");
    public static final SkillSound PAIN_SUPPRESSION_CUSHION = new SkillSound(SoundEvents.MENTAL_PAIN_BLOCK);

    public static final SkillSound MENTAL_TAKEOVER_KEY = register("mental_takeover_key");
    public static final SkillSound MENTAL_TAKEOVER_CLEAR = register("mental_takeover_clear");
    public static final SkillSound MENTAL_TAKEOVER_HIJACK = register("mental_takeover_hijack");
    public static final SkillSound MENTAL_TAKEOVER_ESCAPE = register("mental_takeover_escape");

    public static final SkillSound SENSORY_DISTORTION_KEY = register("sensory_distortion_key");
    public static final SkillSound SENSORY_DISTORTION_CLEAR = register("sensory_distortion_clear");
    public static final SkillSound SENSORY_DISTORTION_VEIL = new SkillSound(SoundEvents.SENSORY_DISTORTION);

    public static final SkillSound COMMAND_POSITIONING_KEY = register("command_positioning_key");
    public static final SkillSound COMMAND_POSITIONING_MOVE = register("command_positioning_move");
    public static final SkillSound COMMAND_POSITIONING_FOLLOW = register("command_positioning_follow");

    public static final SkillSound MIND_DESTRUCTION_TRIGGER = new SkillSound(SoundEvents.MENTAL_MIND_DESTRUCTION);
    public static final SkillSound MIND_DESTRUCTION_PRESSURE = register("mind_destruction_pressure");
    public static final SkillSound MIND_DESTRUCTION_PULSE = register("mind_destruction_pulse");
    public static final SkillSound MIND_DESTRUCTION_COLLAPSE = register("mind_destruction_collapse");
    public static final SkillSound MIND_DESTRUCTION_END = register("mind_destruction_end");

    public static final SkillSound WIDE_AREA_INTERFERENCE_OPEN = register("wide_area_interference_open");
    public static final SkillSound WIDE_AREA_INTERFERENCE_GRID = register("wide_area_interference_grid");
    public static final SkillSound WIDE_AREA_INTERFERENCE_SEND = register("wide_area_interference_send");
    public static final SkillSound WIDE_AREA_INTERFERENCE_CLOSE = register("wide_area_interference_close");

    public static final SkillSound DARKMATTER_GENERATION_START = new SkillSound(SoundEvents.DARKMATTER_GENERATE);
    public static final SkillSound DARKMATTER_GENERATION_CREATE = register("darkmatter_generation_create");
    public static final SkillSound DARKMATTER_GENERATION_ERASE = register("darkmatter_generation_erase");
    public static final SkillSound DARKMATTER_GENERATION_CLOSE = register("darkmatter_generation_close");

    public static final SkillSound DARKMATTER_SHAPING_OPEN = register("darkmatter_shaping_open");
    public static final SkillSound DARKMATTER_SHAPING_SET = register("darkmatter_shaping_set");
    public static final SkillSound DARKMATTER_SHAPING_MATERIAL = register("darkmatter_shaping_material");

    public static final SkillSound DARKMATTER_PHASE_TUNING_ALPHA = register("darkmatter_phase_tuning_alpha");
    public static final SkillSound DARKMATTER_PHASE_TUNING_BETA = register("darkmatter_phase_tuning_beta");
    public static final SkillSound DARKMATTER_PHASE_TUNING_TURN = register("darkmatter_phase_tuning_turn");
    public static final SkillSound DARKMATTER_PHASE_TUNING_SET = new SkillSound(SoundEvents.DARKMATTER_PHASE_TUNE);

    public static final SkillSound DARKMATTER_DISASSEMBLE_RAY = register("darkmatter_disassemble_ray");
    public static final SkillSound DARKMATTER_DISASSEMBLE_SPHERE = register("darkmatter_disassemble_sphere");
    public static final SkillSound DARKMATTER_DISASSEMBLE_RECOVER = register("darkmatter_disassemble_recover");

    public static final SkillSound DARKMATTER_CUT_ALPHA = new SkillSound(SoundEvents.DARKMATTER_CUT);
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

    public static final SkillSound DARKMATTER_SIX_WINGS_OPEN = new SkillSound(SoundEvents.DARKMATTER_WINGS);
    public static final SkillSound DARKMATTER_SIX_WINGS_FLY = register("darkmatter_six_wings_fly");
    public static final SkillSound DARKMATTER_SIX_WINGS_FOLD = register("darkmatter_six_wings_fold");

    public static final SkillSound OUTPUT_CONTROL_OPEN = register("output_control_open");
    public static final SkillSound OUTPUT_CONTROL_UP = register("output_control_up");
    public static final SkillSound OUTPUT_CONTROL_DOWN = register("output_control_down");
    public static final SkillSound OUTPUT_CONTROL_RESET = register("output_control_reset");

    public static final SkillSound BRAIN_DOMAIN_DEVELOPMENT_LEARN = register("brain_domain_development_learn");

    public static final SkillSound MULTIPLE_BRAIN_DOMAIN_SEGMENTATION_LEARN = register("multiple_brain_domain_segmentation_learn");

    public static final SkillSound PARALLEL_THOUGHT_COMPUTATION_LEARN = register("parallel_thought_computation_learn");

    public static final SkillSound COMPLETE_CONSCIOUSNESS_ANALYSIS_LEARN = register("complete_consciousness_analysis_learn");

    public static final SkillSound ABSOLUTE_SELF_CONTROL_LEARN = register("absolute_self_control_learn");

    public static final SkillSound ENDURANCE_TRAINING_LEARN = register("endurance_training_learn");

    public static final SkillSound PHYSICAL_TRAINING_LEARN = register("physical_training_learn");

    private SkillSounds() {
    }

    private static SkillSound register(String path) {
        return new SkillSound(SoundEvents.SOUND_EVENTS.register(path,
                () -> SoundEvent.createVariableRangeEvent(AcademyCraft.academy(path))));
    }

    public static void register(IEventBus bus) {
        SoundEvents.SOUND_EVENTS.register(bus);
    }
}
