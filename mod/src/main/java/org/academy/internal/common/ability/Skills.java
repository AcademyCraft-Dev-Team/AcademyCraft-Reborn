package org.academy.internal.common.ability;

import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.academy.AcademyCraft;
import org.academy.api.common.ability.Skill;
import org.academy.api.common.registries.Registries;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorAccel;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.academy.internal.common.ability.accelerator.skills.lv3.KineticThrow;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.BloodflowReverse;
import org.academy.internal.common.ability.accelerator.skills.lv5.CrossingTheAbyss;
import org.academy.internal.common.ability.accelerator.skills.lv5.PlasmaGeneration;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.BlackWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.PlatinumWing;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.WhiteWing;
import org.academy.internal.common.ability.aeromanip.skills.lv1.AirflowJet;
import org.academy.internal.common.ability.aeromanip.skills.lv1.LaminarBuffer;
import org.academy.internal.common.ability.aeromanip.skills.lv2.BreathingBubble;
import org.academy.internal.common.ability.aeromanip.skills.lv2.FlowSense;
import org.academy.internal.common.ability.aeromanip.skills.lv2.PneumaticGrasp;
import org.academy.internal.common.ability.aeromanip.skills.lv2.TurbulentCavitation;
import org.academy.internal.common.ability.aeromanip.skills.lv3.AtmosphereShield;
import org.academy.internal.common.ability.aeromanip.skills.lv3.LaminarCutter;
import org.academy.internal.common.ability.aeromanip.skills.lv3.RejectingWind;
import org.academy.internal.common.ability.aeromanip.skills.lv3.TailwindField;
import org.academy.internal.common.ability.aeromanip.skills.lv4.Flight;
import org.academy.internal.common.ability.aeromanip.skills.lv4.HighSpeedJet;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.aeromanip.skills.lv5.AdiabaticCompression;
import org.academy.internal.common.ability.aeromanip.skills.lv5.VacuumDomain;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.electromaster.skills.lv1.ElectricalContact;
import org.academy.internal.common.ability.electromaster.skills.lv2.LightningNova;
import org.academy.internal.common.ability.electromaster.skills.lv2.ThunderLance;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentRecharge;
import org.academy.internal.common.ability.electromaster.skills.lv3.CurrentSymbiosis;
import org.academy.internal.common.ability.electromaster.skills.lv3.MagnetManipulation;
import org.academy.internal.common.ability.electromaster.skills.lv3.MineDetect;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeapon;
import org.academy.internal.common.ability.electromaster.skills.lv4.BioelectricOperation;
import org.academy.internal.common.ability.electromaster.skills.lv4.ElectromagneticShield;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.ability.electromaster.skills.lv5.BallLightning;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.electromaster.skills.lv5.LightningStorm;
import org.academy.internal.common.ability.electromaster.skills.lv5.Thunderclap;
import org.academy.internal.common.ability.level0.skills.*;
import org.academy.internal.common.ability.meltdowner.skills.lv1.RadiationIntensify;
import org.academy.internal.common.ability.meltdowner.skills.lv1.SingleHighSpeedElectronBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv2.MiningBeam;
import org.academy.internal.common.ability.meltdowner.skills.lv2.ScatterBomb;
import org.academy.internal.common.ability.meltdowner.skills.lv3.Cloudroom;
import org.academy.internal.common.ability.meltdowner.skills.lv3.LightShield;
import org.academy.internal.common.ability.meltdowner.skills.lv4.JetStrike;
import org.academy.internal.common.ability.meltdowner.skills.lv4.ParticleWaveCannon;
import org.academy.internal.common.ability.meltdowner.skills.lv5.AutoCruiseBeamCannon;
import org.academy.internal.common.ability.meltdowner.skills.lv5.Disintegrate;
import org.academy.internal.common.ability.meltdowner.skills.lv5.ZeroDimensionPoint;
import org.academy.internal.common.ability.teleport.skills.lv1.SpaceFoldingTheorem;
import org.academy.internal.common.ability.teleport.skills.lv1.ThreateningTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.Disarm;
import org.academy.internal.common.ability.teleport.skills.lv2.PiercingTeleportation;
import org.academy.internal.common.ability.teleport.skills.lv2.SelfTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.SpatialSynergy;
import org.academy.internal.common.ability.teleport.skills.lv3.FleshRipping;
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv3.Shackle;
import org.academy.internal.common.ability.teleport.skills.lv4.QuickLocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportSelect;
import org.academy.internal.common.ability.teleport.skills.lv5.ChunkLeap;
import org.academy.internal.common.ability.teleport.skills.lv5.DefensiveTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.Flashing;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;

public final class Skills {
    public static final DeferredRegister<Skill> SKILLS = DeferredRegister.create(Registries.Keys.SKILLS, AcademyCraft.MOD_ID);

    public static final DeferredHolder<Skill, AirflowJet> AIRFLOW_JET = SKILLS.register(SkillNames.AIRFLOW_JET, AirflowJet::new);
    public static final DeferredHolder<Skill, LaminarBuffer> LAMINAR_BUFFER =
            SKILLS.register(SkillNames.LAMINAR_BUFFER, LaminarBuffer::new);

    public static final DeferredHolder<Skill, FlowSense> FLOW_SENSE = SKILLS.register(SkillNames.FLOW_SENSE, FlowSense::new);
    public static final DeferredHolder<Skill, AtmosphereShield> ATMOSPHERE_SHIELD = SKILLS.register(SkillNames.ATMOSPHERE_SHIELD, AtmosphereShield::new);
    public static final DeferredHolder<Skill, BreathingBubble> BREATHING_BUBBLE =
            SKILLS.register(SkillNames.BREATHING_BUBBLE, BreathingBubble::new);

    public static final DeferredHolder<Skill, PneumaticGrasp> PNEUMATIC_GRASP = SKILLS.register(SkillNames.PNEUMATIC_GRASP, PneumaticGrasp::new);
    public static final DeferredHolder<Skill, TurbulentCavitation> TURBULENT_CAVITATION =
            SKILLS.register(SkillNames.TURBULENT_CAVITATION, TurbulentCavitation::new);
    public static final DeferredHolder<Skill, TailwindField> TAILWIND_FIELD = SKILLS.register(SkillNames.TAILWIND_FIELD, TailwindField::new);
    public static final DeferredHolder<Skill, LaminarCutter> LAMINAR_CUTTER = SKILLS.register(SkillNames.LAMINAR_CUTTER, LaminarCutter::new);
    public static final DeferredHolder<Skill, RejectingWind> REJECTING_WIND =
            SKILLS.register(SkillNames.REJECTING_WIND, RejectingWind::new);

    public static final DeferredHolder<Skill, VortexPull> VORTEX_PULL = SKILLS.register(SkillNames.VORTEX_PULL, VortexPull::new);
    public static final DeferredHolder<Skill, HighSpeedJet> HIGH_SPEED_JET =
            SKILLS.register(SkillNames.HIGH_SPEED_JET, HighSpeedJet::new);

    public static final DeferredHolder<Skill, Flight> FLIGHT = SKILLS.register(SkillNames.FLIGHT, Flight::new);
    public static final DeferredHolder<Skill, VacuumDomain> VACUUM_DOMAIN = SKILLS.register(SkillNames.VACUUM_DOMAIN, VacuumDomain::new);
    public static final DeferredHolder<Skill, AdiabaticCompression> ADIABATIC_COMPRESSION =
            SKILLS.register(SkillNames.ADIABATIC_COMPRESSION, AdiabaticCompression::new);

    public static final DeferredHolder<Skill, VectorReflection> VECTOR_REFLECTION = SKILLS.register(SkillNames.VECTOR_REFLECTION, VectorReflection::new);
    public static final DeferredHolder<Skill, ReflectionFilter> REFLECTION_FILTER = SKILLS.register(SkillNames.REFLECTION_FILTER, ReflectionFilter::new);
    public static final DeferredHolder<Skill, VectorBlast> VECTOR_BLAST = SKILLS.register(SkillNames.VECTOR_BLAST, VectorBlast::new);
    public static final DeferredHolder<Skill, VectorAccel> VECTOR_ACCEL = SKILLS.register(SkillNames.VECTOR_ACCEL, VectorAccel::new);
    public static final DeferredHolder<Skill, VectorDeviation> VECTOR_DEVIATION = SKILLS.register(SkillNames.VECTOR_DEVIATION, VectorDeviation::new);
    public static final DeferredHolder<Skill, KineticEnergyApplied> KINETIC_ENERGY_APPLIED = SKILLS.register(SkillNames.KINETIC_ENERGY_APPLIED, KineticEnergyApplied::new);
    public static final DeferredHolder<Skill, KineticThrow> KINETIC_THROW =
            SKILLS.register(SkillNames.KINETIC_THROW, KineticThrow::new);
    public static final DeferredHolder<Skill, DirStrike> DIR_STRIKE = SKILLS.register(SkillNames.DIR_STRIKE, DirStrike::new);
    public static final DeferredHolder<Skill, BloodflowReverse> BLOODFLOW_REVERSE = SKILLS.register(SkillNames.BLOODFLOW_REVERSE, BloodflowReverse::new);
    public static final DeferredHolder<Skill, BlackWing> BLACK_WING = SKILLS.register(SkillNames.BLACK_WING, BlackWing::new);
    public static final DeferredHolder<Skill, WhiteWing> WHITE_WING = SKILLS.register(SkillNames.WHITE_WING, WhiteWing::new);
    public static final DeferredHolder<Skill, PlatinumWing> PLATINUM_WING = SKILLS.register(SkillNames.PLATINUM_WING, PlatinumWing::new);
    public static final DeferredHolder<Skill, CrossingTheAbyss> CROSSING_THE_ABYSS = SKILLS.register(SkillNames.CROSSING_THE_ABYSS, CrossingTheAbyss::new);

    public static final DeferredHolder<Skill, ArcGenerate> ARC_GENERATE = SKILLS.register(SkillNames.ARC_GENERATE, ArcGenerate::new);
    public static final DeferredHolder<Skill, MagnetManipulation> MAGNET_MANIPULATION = SKILLS.register(SkillNames.MAGNET_MANIPULATION, MagnetManipulation::new);
    public static final DeferredHolder<Skill, MineDetect> MINE_DETECT = SKILLS.register(SkillNames.MINE_DETECT, MineDetect::new);
    public static final DeferredHolder<Skill, MagneticWeapon> MAGNETIC_WEAPON = SKILLS.register(SkillNames.MAGNETIC_WEAPON, MagneticWeapon::new);
    public static final DeferredHolder<Skill, CurrentSymbiosis> CURRENT_SYMBIOSIS = SKILLS.register(SkillNames.CURRENT_SYMBIOSIS, CurrentSymbiosis::new);
    public static final DeferredHolder<Skill, BioelectricOperation> BIOELECTRIC_OPERATION = SKILLS.register(SkillNames.BIOELECTRIC_OPERATION, BioelectricOperation::new);
    public static final DeferredHolder<Skill, ElectromagneticShield> ELECTROMAGNETIC_SHIELD = SKILLS.register(SkillNames.ELECTROMAGNETIC_SHIELD, ElectromagneticShield::new);

    public static final DeferredHolder<Skill, IronSandArsenal> IRON_SAND_ARSENAL = SKILLS.register(SkillNames.IRON_SAND_ARSENAL, IronSandArsenal::new);
    public static final DeferredHolder<Skill, ThunderLance> THUNDER_LANCE = SKILLS.register(SkillNames.THUNDER_LANCE, ThunderLance::new);
    public static final DeferredHolder<Skill, Railgun> RAILGUN = SKILLS.register(SkillNames.RAILGUN, Railgun::new);
    public static final DeferredHolder<Skill, BallLightning> BALL_LIGHTNING = SKILLS.register(SkillNames.BALL_LIGHTNING, BallLightning::new);

    public static final DeferredHolder<Skill, SingleHighSpeedElectronBeam> SINGLE_HIGH_SPEED_ELECTRON_BEAM = SKILLS.register(SkillNames.SINGLE_HIGH_SPEED_ELECTRON_BEAM, SingleHighSpeedElectronBeam::new);
    public static final DeferredHolder<Skill, ScatterBomb> SCATTER_BOMB = SKILLS.register(SkillNames.SCATTER_BOMB, ScatterBomb::new);
    public static final DeferredHolder<Skill, RadiationIntensify> RADIATION_INTENSIFY = SKILLS.register(SkillNames.RADIATION_INTENSIFY, RadiationIntensify::new);

    public static final DeferredHolder<Skill, ThreateningTeleport> THREATENING_TELEPORT = SKILLS.register(SkillNames.THREATENING_TELEPORT, ThreateningTeleport::new);
    public static final DeferredHolder<Skill, SpaceFoldingTheorem> SPACE_FOLDING_THEOREM = SKILLS.register(SkillNames.SPACE_FOLDING_THEOREM, SpaceFoldingTheorem::new);
    public static final DeferredHolder<Skill, SelfTeleport> SELF_TELEPORT = SKILLS.register(SkillNames.SELF_TELEPORT, SelfTeleport::new);
    public static final DeferredHolder<Skill, SpatialSynergy> SPATIAL_SYNERGY = SKILLS.register(SkillNames.SPATIAL_SYNERGY, SpatialSynergy::new);
    public static final DeferredHolder<Skill, PiercingTeleportation> PIERCING_TELEPORTATION = SKILLS.register(SkillNames.PIERCING_TELEPORTATION, PiercingTeleportation::new);
    public static final DeferredHolder<Skill, FleshRipping> FLESH_RIPPING = SKILLS.register(SkillNames.FLESH_RIPPING, FleshRipping::new);
    public static final DeferredHolder<Skill, LocationTeleport> LOCATION_TELEPORT = SKILLS.register(SkillNames.LOCATION_TELEPORT, LocationTeleport::new);
    public static final DeferredHolder<Skill, QuickLocationTeleport> QUICK_LOCATION_TELEPORT = SKILLS.register(SkillNames.QUICK_LOCATION_TELEPORT, QuickLocationTeleport::new);
    public static final DeferredHolder<Skill, AreaTeleportSelect> AREA_TELEPORT_SELECT = SKILLS.register(SkillNames.AREA_TELEPORT_SELECT, AreaTeleportSelect::new);
    public static final DeferredHolder<Skill, Flashing> FLASHING = SKILLS.register(SkillNames.FLASHING, Flashing::new);
    public static final DeferredHolder<Skill, DefensiveTeleport> DEFENSIVE_TELEPORT = SKILLS.register(SkillNames.DEFENSIVE_TELEPORT, DefensiveTeleport::new);
    public static final DeferredHolder<Skill, ChunkLeap> CHUNK_LEAP = SKILLS.register(SkillNames.CHUNK_LEAP, ChunkLeap::new);

    public static final DeferredHolder<Skill, SpacialExcision> SPACIAL_EXCISION = SKILLS.register(SkillNames.SPACIAL_EXCISION, SpacialExcision::new);
    public static final DeferredHolder<Skill, CurrentRecharge> CURRENT_RECHARGE = SKILLS.register(SkillNames.CURRENT_RECHARGE, CurrentRecharge::new);
    public static final DeferredHolder<Skill, Disarm> DISARM = SKILLS.register(SkillNames.DISARM, Disarm::new);
    public static final DeferredHolder<Skill, Shackle> SHACKLE = SKILLS.register(SkillNames.SHACKLE, Shackle::new);

    public static final DeferredHolder<Skill, StormWing> STORM_WING = SKILLS.register(SkillNames.STORM_WING, StormWing::new);
    public static final DeferredHolder<Skill, PlasmaGeneration> PLASMA_GENERATION = SKILLS.register(SkillNames.PLASMA_GENERATION, PlasmaGeneration::new);
    public static final DeferredHolder<Skill, ElectricalContact> ELECTRICAL_CONTACT = SKILLS.register(SkillNames.ELECTRICAL_CONTACT, ElectricalContact::new);

    public static final DeferredHolder<Skill, LightningNova> LIGHTNING_NOVA = SKILLS.register(SkillNames.LIGHTNING_NOVA, LightningNova::new);
    public static final DeferredHolder<Skill, LightningStorm> LIGHTNING_STORM = SKILLS.register(SkillNames.LIGHTNING_STORM, LightningStorm::new);
    public static final DeferredHolder<Skill, ForcedEvolution> FORCED_EVOLUTION = SKILLS.register(SkillNames.FORCED_EVOLUTION, ForcedEvolution::new);
    public static final DeferredHolder<Skill, Thunderclap> THUNDERCLAP = SKILLS.register(SkillNames.THUNDERCLAP, Thunderclap::new);
    public static final DeferredHolder<Skill, MiningBeam> MINING_BEAM = SKILLS.register(SkillNames.MINING_BEAM, MiningBeam::new);
    public static final DeferredHolder<Skill, LightShield> LIGHT_SHIELD = SKILLS.register(SkillNames.LIGHT_SHIELD, LightShield::new);
    public static final DeferredHolder<Skill, ParticleWaveCannon> PARTICLE_WAVE_CANNON = SKILLS.register(SkillNames.PARTICLE_WAVE_CANNON, ParticleWaveCannon::new);
    public static final DeferredHolder<Skill, Cloudroom> CLOUDROOM = SKILLS.register(SkillNames.CLOUDROOM, Cloudroom::new);
    public static final DeferredHolder<Skill, JetStrike> JET_STRIKE = SKILLS.register(SkillNames.JET_STRIKE, JetStrike::new);
    public static final DeferredHolder<Skill, Disintegrate> DISINTEGRATE = SKILLS.register(SkillNames.DISINTEGRATE, Disintegrate::new);
    public static final DeferredHolder<Skill, AutoCruiseBeamCannon> AUTO_CRUISE_BEAM_CANNON = SKILLS.register(SkillNames.AUTO_CRUISE_BEAM_CANNON, AutoCruiseBeamCannon::new);

    public static final DeferredHolder<Skill, BrainDomainDevelopment> BRAIN_DOMAIN_DEVELOPMENT = SKILLS.register(SkillNames.BRAIN_DOMAIN_DEVELOPMENT, BrainDomainDevelopment::new);
    public static final DeferredHolder<Skill, MultipleBrainDomainSegmentation> MULTIPLE_BRAIN_DOMAIN_SEGMENTATION = SKILLS.register(SkillNames.MULTIPLE_BRAIN_DOMAIN_SEGMENTATION, MultipleBrainDomainSegmentation::new);
    public static final DeferredHolder<Skill, ParallelThoughtComputation> PARALLEL_THOUGHT_COMPUTATION = SKILLS.register(SkillNames.PARALLEL_THOUGHT_COMPUTATION, ParallelThoughtComputation::new);
    public static final DeferredHolder<Skill, CompleteConsciousnessAnalysis> COMPLETE_CONSCIOUSNESS_ANALYSIS = SKILLS.register(SkillNames.COMPLETE_CONSCIOUSNESS_ANALYSIS, CompleteConsciousnessAnalysis::new);
    public static final DeferredHolder<Skill, AbsoluteSelfControl> ABSOLUTE_SELF_CONTROL = SKILLS.register(SkillNames.ABSOLUTE_SELF_CONTROL, AbsoluteSelfControl::new);
    public static final DeferredHolder<Skill, EnduranceTraining> ENDURANCE_TRAINING = SKILLS.register(SkillNames.ENDURANCE_TRAINING, EnduranceTraining::new);
    public static final DeferredHolder<Skill, PhysicalTraining> PHYSICAL_TRAINING = SKILLS.register(SkillNames.PHYSICAL_TRAINING, PhysicalTraining::new);
    public static final DeferredHolder<Skill, OutputControl> OUTPUT_CONTROL = SKILLS.register(SkillNames.OUTPUT_CONTROL, OutputControl::new);

    private Skills() {
    }

    public static final DeferredHolder<Skill, ZeroDimensionPoint> ZERO_DIMENSION_POINT = SKILLS.register(SkillNames.ZERO_DIMENSION_POINT, ZeroDimensionPoint::new);
}
