package org.academy.internal.common.network;

import org.academy.api.common.ability.pakcet.SkillDataUpdate;
import net.neoforged.bus.api.IEventBus;
import org.misaka.api.common.network.packet.ServerboundRpc;
import org.misaka.api.common.network.packet.PacketRegistry;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.aeromanip.VacuumVisuals;
import org.academy.internal.common.ability.electromaster.skills.lv5.ForcedEvolution;
import org.academy.internal.common.ability.meltdowner.spatial.ZeroDimensionTransferPackets;
import org.academy.internal.common.network.misaka.MisakaEquipmentChargingPacket;
import org.academy.internal.common.network.misaka.RenameMisakaNetworkPacket;
import org.academy.internal.common.network.misaka.MisakaEquipmentEnergyPacket;
import org.academy.internal.common.network.misaka.MisakaEquipmentActionPacket;
import org.academy.internal.common.network.misaka.MisakaEquipmentStatePacket;
import org.academy.api.common.ability.*;
import org.academy.api.common.ability.pakcet.SyncAbilityCategoryPacket;
import org.academy.api.common.ability.pakcet.SyncAbilityDataPacket;
import org.academy.api.common.ability.pakcet.SyncSkillDataPacket;
import org.academy.api.common.sync.packet.SyncDataPacket;
import org.academy.api.common.vanilla.OpenScreenPacket;
import org.academy.api.common.wireless.*;
import org.academy.api.server.ability.SkillTuning;
import org.academy.internal.common.ability.proficiency.ProficiencyPolicy;
import org.academy.internal.common.ability.proficiency.ProficiencySkillSettings;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorDefenseFeedbackPacket;
import org.academy.internal.common.ability.accelerator.reflection.compat.VectorRedirectEffectPacket;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorAccel;
import org.academy.internal.common.ability.accelerator.skills.lv1.VectorBlast;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrikeVisualPacket;
import org.academy.internal.common.ability.accelerator.skills.lv2.KineticEnergyApplied;
import org.academy.internal.common.ability.accelerator.skills.lv3.KineticThrow;
import org.academy.internal.common.ability.accelerator.skills.lv3.VectorDeviation;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionFilter;
import org.academy.internal.common.ability.accelerator.skills.lv4.ReflectionTags;
import org.academy.internal.common.ability.accelerator.skills.lv4.StormWing;
import org.academy.internal.common.ability.accelerator.skills.lv4.VectorReflection;
import org.academy.internal.common.ability.accelerator.skills.lv5.*;
import org.academy.internal.common.ability.accelerator.skills.lv5.wing.*;
import org.academy.internal.common.ability.aeromanip.field.AeromanipFieldSyncPacket;
import org.academy.internal.common.ability.aeromanip.charge.AeromanipChargeSync;
import org.academy.internal.common.ability.aeromanip.network.AirMobilitySyncPacket;
import org.academy.internal.common.ability.aeromanip.network.FlowSensePacket;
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
import org.academy.internal.common.ability.aeromanip.skills.lv4.HighSpeedJet;
import org.academy.internal.common.ability.aeromanip.skills.lv4.VortexPull;
import org.academy.internal.common.ability.aeromanip.skills.lv5.AdiabaticCompression;
import org.academy.internal.common.ability.aeromanip.skills.lv4.Flight;
import org.academy.internal.common.ability.aeromanip.skills.lv5.VacuumDomain;
import org.academy.internal.common.ability.darkmatter.network.SyncDarkmatterStatePacket;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterGeneration;
import org.academy.internal.common.ability.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.internal.common.ability.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.internal.common.ability.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.internal.common.ability.darkmatter.skills.lv4.DarkmatterRepair;
import org.academy.internal.common.ability.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.internal.common.ability.electromaster.skystrike.SkyStrikeVisualPacket;
import org.academy.internal.common.ability.electromaster.skills.lv1.ArcGenerate;
import org.academy.internal.common.ability.electromaster.skills.lv1.ElectricalContact;
import org.academy.internal.common.ability.electromaster.skills.lv2.LightningNova;
import org.academy.internal.common.ability.electromaster.skills.lv2.ThunderLance;
import org.academy.internal.common.ability.electromaster.skills.lv3.*;
import org.academy.internal.common.ability.electromaster.skills.lv3.magneticweapon.MagneticWeapon;
import org.academy.internal.common.ability.electromaster.skills.lv4.BioelectricOperation;
import org.academy.internal.common.ability.electromaster.skills.lv4.ElectromagneticShield;
import org.academy.internal.common.ability.mentalout.skills.lv4.PainSuppression;
import org.academy.internal.common.ability.electromaster.skills.lv4.IronSandArsenal;
import org.academy.internal.common.ability.electromaster.skills.lv4.Railgun;
import org.academy.internal.common.ability.electromaster.skills.lv5.BallLightning;
import org.academy.internal.common.ability.electromaster.skills.lv5.LightningStorm;
import org.academy.internal.common.ability.electromaster.skills.lv5.Thunderclap;
import org.academy.internal.common.ability.level0.skills.OutputControl;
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
import org.academy.internal.common.ability.mentalout.control.MentalIntrusionManager;
import org.academy.internal.common.ability.mentalout.resistance.MentalResistanceManager;
import org.academy.internal.common.ability.mentalout.network.MentaloutRosterPackets;
import org.academy.internal.common.ability.mentalout.control.PlayerControlSessionManager;
import org.academy.internal.common.ability.mentalout.precision.PrecisionOperationManager;
import org.academy.internal.common.ability.mentalout.skills.lv1.MentalIntervention;
import org.academy.internal.common.ability.mentalout.skills.lv1.TargetMisidentification;
import org.academy.internal.common.ability.mentalout.skills.lv2.MentalStupor;
import org.academy.internal.common.ability.mentalout.skills.lv3.CommandPositioning;
import org.academy.internal.common.ability.mentalout.skills.lv3.ImpressionManipulation;
import org.academy.internal.common.ability.mentalout.skills.lv5.MindDestruction;
import org.academy.internal.common.ability.mentalout.skills.lv5.WideAreaInterference;
import org.academy.internal.common.ability.program.AbilityProgramManager;
import org.academy.internal.common.ability.program.ProgramKeyState;
import org.academy.internal.common.ability.program.ProgramSight;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.network.InstantTeleportSyncPacket;
import org.academy.internal.common.ability.teleport.skills.lv1.ThreateningTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.Disarm;
import org.academy.internal.common.ability.teleport.skills.lv2.PiercingTeleportation;
import org.academy.internal.common.ability.teleport.skills.lv2.SelfTeleport;
import org.academy.internal.common.ability.teleport.skills.lv2.SpatialSynergy;
import org.academy.internal.common.ability.teleport.skills.lv3.FleshRipping;
import org.academy.internal.common.ability.teleport.skills.lv3.LocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv3.Shackle;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportSelect;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportSetup;
import org.academy.internal.common.ability.teleport.skills.lv4.area.AreaTeleportStart;
import org.academy.internal.common.ability.teleport.skills.lv4.QuickLocationTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.DefensiveTeleport;
import org.academy.internal.common.ability.teleport.skills.lv5.Flashing;
import org.academy.internal.common.ability.teleport.skills.lv5.SpacialExcision;
import org.academy.internal.common.attribute.PropsPackets;
import org.academy.internal.common.network.MagneticHookActionPacket;
import org.academy.internal.common.network.misaka.MisakaDeviceQuotaSyncPacket;
import org.academy.internal.common.network.misaka.MisakaNetManageDataPacket;
import org.academy.internal.common.network.misaka.MisakaOrbitalChargePacket;
import org.academy.internal.common.network.misaka.MisakaTrackingPacket;
import org.academy.internal.common.network.misaka.MisakaPanelDataPacket;
import org.academy.internal.common.network.misaka.RequestMisakaNetManagePacket;
import org.academy.internal.common.network.misaka.RequestMisakaPanelPacket;
import org.academy.internal.common.network.misaka.MisakaSisterHandInteractPacket;
import org.academy.internal.common.network.misaka.SetMisakaAbilityPacket;
import org.academy.internal.common.network.misaka.SetMisakaDeviceAllocationPacket;
import org.academy.internal.common.network.misaka.SetMisakaNetworkAllocationPacket;
import org.academy.internal.common.network.misaka.DisconnectMisakaFromNetworkPacket;
import org.academy.internal.common.network.misaka.SetMisakaNetworkPermissionPacket;
import org.academy.internal.common.network.misaka.TransferDeviceOwnerPacket;
import org.academy.internal.common.network.misaka.SetMisakaNetworkNodePacket;
import org.academy.internal.common.network.misaka.SetMisakaWanderAnchorPacket;
import org.academy.internal.common.network.misaka.SetMisakaWanderStylePacket;
import org.academy.internal.common.network.misaka.TogglePickUpMisakaPacket;
import org.academy.internal.common.world.damagesource.DestroyBlocksSetting;
import org.academy.internal.common.world.damagesource.FriendlyFireSetting;
import org.academy.internal.common.world.damagesource.PvpSetting;
import org.academy.internal.common.world.item.CoinItem;
import org.academy.internal.common.world.item.ImagPhaseDowsingRodItem;
import org.misaka.api.common.network.packet.PacketType;

public final class PacketTypes {
    public static final PacketRegistry PACKET_TYPES = new PacketRegistry(AcademyCraft.MOD_ID);

    public static final PacketType<SkillSoundPacket> SKILL_SOUND =
            PACKET_TYPES.clientbound("skill_sound", SkillSoundPacket.class, () -> SkillSoundPacket.CODEC);
    public static final PacketType<SyncDataPacket> SYNC_DATA =
            PACKET_TYPES.clientbound("sync_data", SyncDataPacket.class, () -> SyncDataPacket.CODEC);
    public static final PacketType<SkillTuning.SyncPacket> SKILL_TUNING_SYNC =
            PACKET_TYPES.clientbound("skill_tuning_sync", SkillTuning.SyncPacket.class, () -> SkillTuning.SyncPacket.CODEC);
    public static final PacketType<SyncAbilityCategoryPacket> SYNC_ABILITY_CATEGORY =
            PACKET_TYPES.clientbound("sync_ability_category", SyncAbilityCategoryPacket.class, () -> SyncAbilityCategoryPacket.CODEC);
    public static final PacketType<SyncAbilityDataPacket> SYNC_ABILITY_DATA =
            PACKET_TYPES.clientbound("sync_ability_data", SyncAbilityDataPacket.class, () -> SyncAbilityDataPacket.CODEC);
    public static final PacketType<SyncSkillDataPacket> SYNC_SKILL_DATA =
            PACKET_TYPES.clientbound("sync_skill_data", SyncSkillDataPacket.class, () -> SyncSkillDataPacket.CODEC);
    public static final PacketType<ConnectNodePacket> CONNECT_NODE =
            PACKET_TYPES.serverbound("connect_node", ConnectNodePacket.class, () -> ConnectNodePacket.CODEC);
    public static final PacketType<DisconnectNodePacket> DISCONNECT_NODE =
            PACKET_TYPES.serverbound("disconnect_node", DisconnectNodePacket.class, () -> DisconnectNodePacket.CODEC);
    public static final PacketType<SetNodeNamePacket> SET_NODE_NAME =
            PACKET_TYPES.serverbound("set_node_name", SetNodeNamePacket.class, () -> SetNodeNamePacket.CODEC);
    public static final PacketType<SetNodePassPacket> SET_NODE_PASS =
            PACKET_TYPES.serverbound("set_node_pass", SetNodePassPacket.class, () -> SetNodePassPacket.CODEC);
    public static final PacketType<OpenScreenPacket> OPEN_SCREEN =
            PACKET_TYPES.clientbound("open_screen", OpenScreenPacket.class, () -> OpenScreenPacket.CODEC);
    public static final ServerboundRpc<LearnSkillPacket, LearnSkillPacket.Response> LEARN_SKILL =
            PACKET_TYPES.serverboundRpc(
                    "learn_skill", LearnSkillPacket.class, () -> LearnSkillPacket.CODEC,
                    "learn_skill_response", LearnSkillPacket.Response.class, () -> LearnSkillPacket.Response.CODEC);
    public static final ServerboundRpc<GetAvailableNodesPacket, GetAvailableNodesPacket.Response> GET_AVAILABLE_NODES =
            PACKET_TYPES.serverboundRpc(
                    "get_available_nodes", GetAvailableNodesPacket.class, () -> GetAvailableNodesPacket.CODEC,
                    "get_available_nodes_response", GetAvailableNodesPacket.Response.class, () -> GetAvailableNodesPacket.Response.CODEC);
    public static final ServerboundRpc<GetCurrentNodePacket, GetCurrentNodePacket.Response> GET_CURRENT_NODE =
            PACKET_TYPES.serverboundRpc(
                    "get_current_node", GetCurrentNodePacket.class, () -> GetCurrentNodePacket.CODEC,
                    "get_current_node_response", GetCurrentNodePacket.Response.class, () -> GetCurrentNodePacket.Response.CODEC);
    public static final ServerboundRpc<StartSkillDevPacket, StartSkillDevPacket.Response> START_SKILL_DEV =
            PACKET_TYPES.serverboundRpc(
                    "start_skill_dev", StartSkillDevPacket.class, () -> StartSkillDevPacket.CODEC,
                    "start_skill_dev_response", StartSkillDevPacket.Response.class, () -> StartSkillDevPacket.Response.CODEC);
    public static final ServerboundRpc<StartLevelDevPacket, StartLevelDevPacket.Response> START_LEVEL_DEV =
            PACKET_TYPES.serverboundRpc(
                    "start_level_dev", StartLevelDevPacket.class, () -> StartLevelDevPacket.CODEC,
                    "start_level_dev_response", StartLevelDevPacket.Response.class, () -> StartLevelDevPacket.Response.CODEC);
    public static final PacketType<DevSyncPacket> DEV_SYNC =
            PACKET_TYPES.clientbound("dev_sync", DevSyncPacket.class, () -> DevSyncPacket.CODEC);
    public static final PacketType<StopDevPacket> STOP_DEV =
            PACKET_TYPES.serverbound("stop_dev", StopDevPacket.class, () -> StopDevPacket.CODEC);
    public static final PacketType<EntityExecutionStatePacket> ENTITY_EXECUTION_STATE =
            PACKET_TYPES.clientbound("entity_execution_state", EntityExecutionStatePacket.class, () -> EntityExecutionStatePacket.CODEC);
    public static final PacketType<EntityExecutionAckPacket> ENTITY_EXECUTION_ACK =
            PACKET_TYPES.serverbound("entity_execution_ack", EntityExecutionAckPacket.class, () -> EntityExecutionAckPacket.CODEC);
    public static final PacketType<VacuumVisuals.Update> VACUUM_VISUAL =
            PACKET_TYPES.clientbound("vacuum_visual", VacuumVisuals.Update.class, () -> VacuumVisuals.Update.CODEC);
    public static final PacketType<ChunkLeapPackets.TravelPacket> CHUNK_LEAP_TRAVEL =
            PACKET_TYPES.clientbound("chunk_leap_travel", ChunkLeapPackets.TravelPacket.class, () -> ChunkLeapPackets.TravelPacket.CODEC);
    public static final PacketType<WhiteWing.ActionPacket> WHITE_WING_ACTION =
            PACKET_TYPES.serverbound("white_wing_action", WhiteWing.ActionPacket.class, () -> WhiteWing.ActionPacket.CODEC);
    public static final PacketType<WhiteWingStatePacket> WHITE_WING_STATE =
            PACKET_TYPES.clientbound("white_wing_state", WhiteWingStatePacket.class, () -> WhiteWingStatePacket.CODEC);
    public static final PacketType<VectorRedirectEffectPacket> VECTOR_REDIRECT_EFFECT =
            PACKET_TYPES.clientbound("vector_redirect_effect", VectorRedirectEffectPacket.class, () -> VectorRedirectEffectPacket.CODEC);
    public static final PacketType<CrossingTheAbyss.SeparatePacket> CROSSING_THE_ABYSS_SEPARATE =
            PACKET_TYPES.serverbound("crossing_the_abyss_separate", CrossingTheAbyss.SeparatePacket.class, () -> CrossingTheAbyss.SeparatePacket.CODEC);
    public static final PacketType<AcceleratorVisualPacket> ACCELERATOR_VISUAL =
            PACKET_TYPES.clientbound("accelerator_visual", AcceleratorVisualPacket.class, () -> AcceleratorVisualPacket.CODEC);
    public static final PacketType<ProficiencyPolicy.SyncPacket> PROFICIENCY_POLICY_SYNC =
            PACKET_TYPES.clientbound("proficiency_policy_sync", ProficiencyPolicy.SyncPacket.class, () -> ProficiencyPolicy.SyncPacket.CODEC);
    public static final PacketType<EntityCutEffectPacket> ENTITY_CUT_EFFECT =
            PACKET_TYPES.clientbound("entity_cut_effect", EntityCutEffectPacket.class, () -> EntityCutEffectPacket.CODEC);
    public static final PacketType<BlockDebrisPacket> BLOCK_DEBRIS =
            PACKET_TYPES.clientbound("block_debris", BlockDebrisPacket.class, () -> BlockDebrisPacket.CODEC);
    public static final PacketType<BeamMeltPacket> BEAM_MELT =
            PACKET_TYPES.clientbound("beam_melt", BeamMeltPacket.class, () -> BeamMeltPacket.CODEC);
    public static final PacketType<TemporalImmunitySyncPacket> TEMPORAL_IMMUNITY_SYNC =
            PACKET_TYPES.clientbound("temporal_immunity_sync", TemporalImmunitySyncPacket.class, () -> TemporalImmunitySyncPacket.CODEC);
    public static final PacketType<ProficiencySkillSettings.SetPacket> PROFICIENCY_SKILL_OPTION_SET =
            PACKET_TYPES.serverbound("proficiency_skill_option_set", ProficiencySkillSettings.SetPacket.class, () -> ProficiencySkillSettings.SetPacket.CODEC);
    public static final PacketType<ProficiencySkillSettings.SetModePacket> PROFICIENCY_SKILL_MODE_SET =
            PACKET_TYPES.serverbound("proficiency_skill_mode_set", ProficiencySkillSettings.SetModePacket.class, () -> ProficiencySkillSettings.SetModePacket.CODEC);
    public static final PacketType<PropsPackets.SyncPacket> PROPS_SYNC =
            PACKET_TYPES.clientbound("props_sync", PropsPackets.SyncPacket.class, () -> PropsPackets.SyncPacket.CODEC);
    public static final PacketType<PropsPackets.RequestSyncPacket> PROPS_REQUEST_SYNC =
            PACKET_TYPES.serverbound("props_request_sync", PropsPackets.RequestSyncPacket.class, () -> PropsPackets.RequestSyncPacket.CODEC);
    public static final PacketType<PropsPackets.SetLockPacket> PROPS_SET_LOCK =
            PACKET_TYPES.serverbound("props_set_lock", PropsPackets.SetLockPacket.class, () -> PropsPackets.SetLockPacket.CODEC);
    public static final PacketType<PropsPackets.StartPacket> PROPS_START =
            PACKET_TYPES.serverbound("props_start", PropsPackets.StartPacket.class, () -> PropsPackets.StartPacket.CODEC);
    public static final PacketType<OutputControl.SettingsPacket> OUTPUT_CONTROL_SETTINGS =
            PACKET_TYPES.serverbound("output_control_settings", OutputControl.SettingsPacket.class, () -> OutputControl.SettingsPacket.CODEC);
    public static final PacketType<InstantTeleportSyncPacket> INSTANT_TELEPORT_SYNC =
            PACKET_TYPES.clientbound("instant_teleport_sync", InstantTeleportSyncPacket.class, () -> InstantTeleportSyncPacket.CODEC);
    public static final PacketType<MusicSyncPackets.SharePacket> MUSIC_SHARE =
            PACKET_TYPES.serverbound("music_share", MusicSyncPackets.SharePacket.class, () -> MusicSyncPackets.SharePacket.CODEC);
    public static final PacketType<MusicSyncPackets.SyncPacket> MUSIC_SYNC =
            PACKET_TYPES.clientbound("music_sync", MusicSyncPackets.SyncPacket.class, () -> MusicSyncPackets.SyncPacket.CODEC);
    public static final PacketType<MusicRoomPackets.ActionPacket> MUSIC_ROOM_ACTION =
            PACKET_TYPES.serverbound("music_room_action", MusicRoomPackets.ActionPacket.class, () -> MusicRoomPackets.ActionPacket.CODEC);
    public static final PacketType<MusicRoomPackets.SyncPacket> MUSIC_ROOM_SYNC =
            PACKET_TYPES.clientbound("music_room_sync", MusicRoomPackets.SyncPacket.class, () -> MusicRoomPackets.SyncPacket.CODEC);
    public static final PacketType<MusicRoomPackets.ListPacket> MUSIC_ROOM_LIST =
            PACKET_TYPES.clientbound("music_room_list", MusicRoomPackets.ListPacket.class, () -> MusicRoomPackets.ListPacket.CODEC);
    public static final PacketType<MusicRoomPackets.PendingNoticePacket> MUSIC_ROOM_PENDING =
            PACKET_TYPES.clientbound("music_room_pending", MusicRoomPackets.PendingNoticePacket.class, () -> MusicRoomPackets.PendingNoticePacket.CODEC);
    public static final PacketType<MusicJukeboxPackets.ActionPacket> MUSIC_JUKEBOX_ACTION =
            PACKET_TYPES.serverbound("music_jukebox_action", MusicJukeboxPackets.ActionPacket.class, () -> MusicJukeboxPackets.ActionPacket.CODEC);
    public static final PacketType<MusicJukeboxPackets.SyncPacket> MUSIC_JUKEBOX_SYNC =
            PACKET_TYPES.clientbound("music_jukebox_sync", MusicJukeboxPackets.SyncPacket.class, () -> MusicJukeboxPackets.SyncPacket.CODEC);
    public static final PacketType<MusicAccountPackets.ResolveRequestPacket> MUSIC_RESOLVE_REQUEST =
            PACKET_TYPES.serverbound("music_resolve_request", MusicAccountPackets.ResolveRequestPacket.class, () -> MusicAccountPackets.ResolveRequestPacket.CODEC);
    public static final PacketType<MusicAccountPackets.ResolveResponsePacket> MUSIC_RESOLVE_RESPONSE =
            PACKET_TYPES.clientbound("music_resolve_response", MusicAccountPackets.ResolveResponsePacket.class, () -> MusicAccountPackets.ResolveResponsePacket.CODEC);
    public static final PacketType<MusicAccountPackets.AccountActionPacket> MUSIC_ACCOUNT_ACTION =
            PACKET_TYPES.serverbound("music_account_action", MusicAccountPackets.AccountActionPacket.class, () -> MusicAccountPackets.AccountActionPacket.CODEC);
    public static final PacketType<MusicAccountPackets.AccountStatusPacket> MUSIC_ACCOUNT_STATUS =
            PACKET_TYPES.clientbound("music_account_status", MusicAccountPackets.AccountStatusPacket.class, () -> MusicAccountPackets.AccountStatusPacket.CODEC);
    public static final PacketType<MusicAccountPackets.ServerPlaylistPacket> MUSIC_SERVER_PLAYLIST =
            PACKET_TYPES.clientbound("music_server_playlist", MusicAccountPackets.ServerPlaylistPacket.class, () -> MusicAccountPackets.ServerPlaylistPacket.CODEC);
    public static final PacketType<MusicAccountPackets.PlaylistRequestPacket> MUSIC_PLAYLIST_REQUEST =
            PACKET_TYPES.serverbound("music_playlist_request", MusicAccountPackets.PlaylistRequestPacket.class, () -> MusicAccountPackets.PlaylistRequestPacket.CODEC);
    public static final PacketType<CoinItem.ThrowCoinPacket> THROW_COIN_WITH_VELOCITY =
            PACKET_TYPES.serverbound("throw_coin_with_velocity", CoinItem.ThrowCoinPacket.class, () -> CoinItem.ThrowCoinPacket.CODEC);
    public static final PacketType<ImagPhaseDowsingRodItem.SyncPacket> IMAG_PHASE_DOWSING_SYNC =
            PACKET_TYPES.clientbound("imag_phase_dowsing_sync", ImagPhaseDowsingRodItem.SyncPacket.class, () -> ImagPhaseDowsingRodItem.SyncPacket.CODEC);
    public static final PacketType<AirflowJet.StartPacket> AIRFLOW_JET_START =
            PACKET_TYPES.serverbound("airflow_jet_start", AirflowJet.StartPacket.class, () -> AirflowJet.StartPacket.CODEC);
    public static final PacketType<AirflowJet.StopPacket> AIRFLOW_JET_STOP =
            PACKET_TYPES.serverbound("airflow_jet_stop", AirflowJet.StopPacket.class, () -> AirflowJet.StopPacket.CODEC);
    public static final PacketType<LaminarBuffer.StartPacket> LAMINAR_BUFFER_START =
            PACKET_TYPES.serverbound("laminar_buffer_start", LaminarBuffer.StartPacket.class, () -> LaminarBuffer.StartPacket.CODEC);
    public static final PacketType<LaminarBuffer.StopPacket> LAMINAR_BUFFER_STOP =
            PACKET_TYPES.serverbound("laminar_buffer_stop", LaminarBuffer.StopPacket.class, () -> LaminarBuffer.StopPacket.CODEC);
    public static final PacketType<BreathingBubble.CastPacket> BREATHING_BUBBLE_CAST =
            PACKET_TYPES.serverbound("breathing_bubble_cast", BreathingBubble.CastPacket.class, () -> BreathingBubble.CastPacket.CODEC);
    public static final PacketType<FlowSensePacket> FLOW_SENSE_SYNC =
            PACKET_TYPES.clientbound("flow_sense_sync_v2", FlowSensePacket.class, () -> FlowSensePacket.CODEC);
    public static final PacketType<FlowSense.TogglePacket> FLOW_SENSE_TOGGLE =
            PACKET_TYPES.serverbound("flow_sense_toggle", FlowSense.TogglePacket.class, () -> FlowSense.TogglePacket.CODEC);
    public static final PacketType<AeromanipChargeSync.Request> AEROMANIP_CHARGE_REQUEST =
            PACKET_TYPES.serverbound("aeromanip_charge_request", AeromanipChargeSync.Request.class, () -> AeromanipChargeSync.Request.CODEC);
    public static final PacketType<AeromanipChargeSync.State> AEROMANIP_CHARGE_STATE =
            PACKET_TYPES.clientbound("aeromanip_charge_state", AeromanipChargeSync.State.class, () -> AeromanipChargeSync.State.CODEC);
    public static final PacketType<AeromanipFieldSyncPacket> AEROMANIP_FIELD_SYNC =
            PACKET_TYPES.clientbound("aeromanip_field_sync", AeromanipFieldSyncPacket.class, () -> AeromanipFieldSyncPacket.CODEC);
    public static final PacketType<AirMobilitySyncPacket> AIR_MOBILITY_SYNC =
            PACKET_TYPES.clientbound("air_mobility_sync", AirMobilitySyncPacket.class, () -> AirMobilitySyncPacket.CODEC);
    public static final PacketType<PneumaticGrasp.StartPacket> PNEUMATIC_GRASP_START =
            PACKET_TYPES.serverbound("pneumatic_grasp_start", PneumaticGrasp.StartPacket.class, () -> PneumaticGrasp.StartPacket.CODEC);
    public static final PacketType<PneumaticGrasp.StopPacket> PNEUMATIC_GRASP_STOP =
            PACKET_TYPES.serverbound("pneumatic_grasp_stop", PneumaticGrasp.StopPacket.class, () -> PneumaticGrasp.StopPacket.CODEC);
    public static final PacketType<PneumaticGrasp.AdjustDistancePacket> PNEUMATIC_GRASP_ADJUST_DISTANCE =
            PACKET_TYPES.serverbound("pneumatic_grasp_adjust_distance", PneumaticGrasp.AdjustDistancePacket.class, () -> PneumaticGrasp.AdjustDistancePacket.CODEC);
    public static final PacketType<LaminarCutter.StartPacket> LAMINAR_CUTTER_START =
            PACKET_TYPES.serverbound("laminar_cutter_start", LaminarCutter.StartPacket.class, () -> LaminarCutter.StartPacket.CODEC);
    public static final PacketType<LaminarCutter.StopPacket> LAMINAR_CUTTER_STOP =
            PACKET_TYPES.serverbound("laminar_cutter_stop", LaminarCutter.StopPacket.class, () -> LaminarCutter.StopPacket.CODEC);
    public static final PacketType<VortexPull.StartPacket> VORTEX_PULL_START =
            PACKET_TYPES.serverbound("vortex_pull_start", VortexPull.StartPacket.class, () -> VortexPull.StartPacket.CODEC);
    public static final PacketType<VortexPull.StopPacket> VORTEX_PULL_STOP =
            PACKET_TYPES.serverbound("vortex_pull_stop", VortexPull.StopPacket.class, () -> VortexPull.StopPacket.CODEC);
    public static final PacketType<RejectingWind.StartPacket> REJECTING_WIND_START =
            PACKET_TYPES.serverbound("rejecting_wind_start", RejectingWind.StartPacket.class, () -> RejectingWind.StartPacket.CODEC);
    public static final PacketType<RejectingWind.StopPacket> REJECTING_WIND_STOP =
            PACKET_TYPES.serverbound("rejecting_wind_stop", RejectingWind.StopPacket.class, () -> RejectingWind.StopPacket.CODEC);
    public static final PacketType<HighSpeedJet.PlacePacket> HIGH_SPEED_JET_PLACE =
            PACKET_TYPES.serverbound("high_speed_jet_place", HighSpeedJet.PlacePacket.class, () -> HighSpeedJet.PlacePacket.CODEC);
    public static final PacketType<HighSpeedJet.ActivatePacket> HIGH_SPEED_JET_ACTIVATE =
            PACKET_TYPES.serverbound("high_speed_jet_activate", HighSpeedJet.ActivatePacket.class, () -> HighSpeedJet.ActivatePacket.CODEC);
    public static final PacketType<TailwindField.StartPacket> TAILWIND_FIELD_START =
            PACKET_TYPES.serverbound("tailwind_field_start", TailwindField.StartPacket.class, () -> TailwindField.StartPacket.CODEC);
    public static final PacketType<TailwindField.StopPacket> TAILWIND_FIELD_STOP =
            PACKET_TYPES.serverbound("tailwind_field_stop", TailwindField.StopPacket.class, () -> TailwindField.StopPacket.CODEC);
    public static final PacketType<AdiabaticCompression.StartPacket> ADIABATIC_COMPRESSION_START =
            PACKET_TYPES.serverbound("adiabatic_compression_start", AdiabaticCompression.StartPacket.class, () -> AdiabaticCompression.StartPacket.CODEC);
    public static final PacketType<AdiabaticCompression.StopPacket> ADIABATIC_COMPRESSION_STOP =
            PACKET_TYPES.serverbound("adiabatic_compression_stop", AdiabaticCompression.StopPacket.class, () -> AdiabaticCompression.StopPacket.CODEC);
    public static final PacketType<AtmosphereShield.TogglePacket> ATMOSPHERE_SHIELD_TOGGLE =
            PACKET_TYPES.serverbound("atmosphere_shield_toggle", AtmosphereShield.TogglePacket.class, () -> AtmosphereShield.TogglePacket.CODEC);
    public static final PacketType<TurbulentCavitation.TogglePacket> TURBULENT_CAVITATION_TOGGLE =
            PACKET_TYPES.serverbound("turbulent_cavitation_toggle", TurbulentCavitation.TogglePacket.class, () -> TurbulentCavitation.TogglePacket.CODEC);
    public static final PacketType<Flight.TogglePacket> FLIGHT_TOGGLE =
            PACKET_TYPES.serverbound("flight_toggle", Flight.TogglePacket.class, () -> Flight.TogglePacket.CODEC);
    public static final PacketType<VacuumDomain.TogglePacket> VACUUM_DOMAIN_TOGGLE =
            PACKET_TYPES.serverbound("vacuum_domain_toggle", VacuumDomain.TogglePacket.class, () -> VacuumDomain.TogglePacket.CODEC);
    public static final PacketType<StormWing.TogglePacket> STORM_WING_TOGGLE =
            PACKET_TYPES.serverbound("storm_wing_toggle", StormWing.TogglePacket.class, () -> StormWing.TogglePacket.CODEC);
    public static final PacketType<StormWing.ControlPacket> STORM_WING_CONTROL =
            PACKET_TYPES.serverbound("storm_wing_control", StormWing.ControlPacket.class, () -> StormWing.ControlPacket.CODEC);
    public static final PacketType<VectorAccel.StartPacket> VECTOR_ACCEL_START =
            PACKET_TYPES.serverbound("vector_accel_start", VectorAccel.StartPacket.class, () -> VectorAccel.StartPacket.CODEC);
    public static final PacketType<VectorAccel.DashPacket> VECTOR_ACCEL_DASH =
            PACKET_TYPES.serverbound("vector_accel_dash", VectorAccel.DashPacket.class, () -> VectorAccel.DashPacket.CODEC);
    public static final PacketType<ArcGenerate.GeneratePacket> ARC_GENERATE_GENERATE =
            PACKET_TYPES.serverbound("arc_generate_generate", ArcGenerate.GeneratePacket.class, () -> ArcGenerate.GeneratePacket.CODEC);
    public static final PacketType<MagnetManipulation.MoveStartPacket> MAGNET_MANIPULATION_MOVE_START =
            PACKET_TYPES.serverbound("magnet_manipulation_move_start", MagnetManipulation.MoveStartPacket.class, () -> MagnetManipulation.MoveStartPacket.CODEC);
    public static final PacketType<MagnetManipulation.MoveStopPacket> MAGNET_MANIPULATION_MOVE_STOP =
            PACKET_TYPES.serverbound("magnet_manipulation_move_stop", MagnetManipulation.MoveStopPacket.class, () -> MagnetManipulation.MoveStopPacket.CODEC);
    public static final PacketType<MagnetManipulation.MoveDistancePacket> MAGNET_MANIPULATION_MOVE_DISTANCE =
            PACKET_TYPES.serverbound("magnet_manipulation_move_distance", MagnetManipulation.MoveDistancePacket.class, () -> MagnetManipulation.MoveDistancePacket.CODEC);
    public static final PacketType<MineDetect.TogglePacket> MINE_DETECT_TOGGLE =
            PACKET_TYPES.serverbound("mine_detect_toggle", MineDetect.TogglePacket.class, () -> MineDetect.TogglePacket.CODEC);
    public static final PacketType<ElectromagneticShield.TogglePacket> ELECTROMAGNETIC_SHIELD_TOGGLE =
            PACKET_TYPES.serverbound("electromagnetic_shield_toggle", ElectromagneticShield.TogglePacket.class, () -> ElectromagneticShield.TogglePacket.CODEC);
    public static final PacketType<CurrentSymbiosis.TogglePacket> CURRENT_SYMBIOSIS_TOGGLE =
            PACKET_TYPES.serverbound("current_symbiosis_toggle", CurrentSymbiosis.TogglePacket.class, () -> CurrentSymbiosis.TogglePacket.CODEC);
    public static final PacketType<BioelectricOperation.TogglePacket> BIOELECTRIC_OPERATION_TOGGLE =
            PACKET_TYPES.serverbound("bioelectric_operation_toggle", BioelectricOperation.TogglePacket.class, () -> BioelectricOperation.TogglePacket.CODEC);
    public static final PacketType<BallLightning.ActivatePacket> LIGHTNING_NOVA_ACTIVATE =
            PACKET_TYPES.serverbound("ball_lightning_activate", BallLightning.ActivatePacket.class, () -> BallLightning.ActivatePacket.CODEC);
    public static final PacketType<Railgun.StartPacket> RAILGUN_START_CHARGE =
            PACKET_TYPES.serverbound("railgun_start_charge", Railgun.StartPacket.class, () -> Railgun.StartPacket.CODEC);
    public static final PacketType<Railgun.EndPacket> RAILGUN_END_CHARGE =
            PACKET_TYPES.serverbound("railgun_end_charge", Railgun.EndPacket.class, () -> Railgun.EndPacket.CODEC);
    public static final PacketType<SingleHighSpeedElectronBeam.ShootPacket> SINGLE_HIGH_SPEED_ELECTRON_BEAM_SHOOT =
            PACKET_TYPES.serverbound("single_high_speed_electron_beam_shoot", SingleHighSpeedElectronBeam.ShootPacket.class, () -> SingleHighSpeedElectronBeam.ShootPacket.CODEC);
    public static final PacketType<ScatterBomb.ShootPacket> SCATTER_BOMB_SHOOT =
            PACKET_TYPES.serverbound("scatter_bomb_shoot", ScatterBomb.ShootPacket.class, () -> ScatterBomb.ShootPacket.CODEC);
    public static final PacketType<SelfTeleport.SelfTeleportPacket> SELF_TELEPORT =
            PACKET_TYPES.serverbound("self_teleport", SelfTeleport.SelfTeleportPacket.class, () -> SelfTeleport.SelfTeleportPacket.CODEC);
    public static final PacketType<ThreateningTeleport.CastPacket> THREATENING_TELEPORT_CAST =
            PACKET_TYPES.serverbound("threatening_teleport_cast", ThreateningTeleport.CastPacket.class, () -> ThreateningTeleport.CastPacket.CODEC);
    public static final PacketType<FleshRipping.CastPacket> FLESH_RIPPING_CAST =
            PACKET_TYPES.serverbound("flesh_ripping_cast", FleshRipping.CastPacket.class, () -> FleshRipping.CastPacket.CODEC);
    public static final PacketType<LocationTeleport.RequestMarksPacket> LOCATION_TELEPORT_REQUEST =
            PACKET_TYPES.serverbound("location_teleport_request", LocationTeleport.RequestMarksPacket.class, () -> LocationTeleport.RequestMarksPacket.CODEC);
    public static final PacketType<LocationTeleport.SaveMarkPacket> LOCATION_TELEPORT_SAVE =
            PACKET_TYPES.serverbound("location_teleport_save", LocationTeleport.SaveMarkPacket.class, () -> LocationTeleport.SaveMarkPacket.CODEC);
    public static final PacketType<LocationTeleport.RemoveMarkPacket> LOCATION_TELEPORT_REMOVE =
            PACKET_TYPES.serverbound("location_teleport_remove", LocationTeleport.RemoveMarkPacket.class, () -> LocationTeleport.RemoveMarkPacket.CODEC);
    public static final PacketType<LocationTeleport.SelectMarkPacket> LOCATION_TELEPORT_SELECT =
            PACKET_TYPES.serverbound("location_teleport_select", LocationTeleport.SelectMarkPacket.class, () -> LocationTeleport.SelectMarkPacket.CODEC);
    public static final PacketType<LocationTeleport.TeleportToMarkPacket> LOCATION_TELEPORT_RUN =
            PACKET_TYPES.serverbound("location_teleport_run", LocationTeleport.TeleportToMarkPacket.class, () -> LocationTeleport.TeleportToMarkPacket.CODEC);
    public static final PacketType<LocationTeleport.MarksSyncPacket> LOCATION_TELEPORT_SYNC =
            PACKET_TYPES.clientbound("location_teleport_sync", LocationTeleport.MarksSyncPacket.class, () -> LocationTeleport.MarksSyncPacket.CODEC);
    public static final PacketType<QuickLocationTeleport.RunPacket> QUICK_LOCATION_TELEPORT_RUN =
            PACKET_TYPES.serverbound("quick_location_teleport_run", QuickLocationTeleport.RunPacket.class, () -> QuickLocationTeleport.RunPacket.CODEC);
    public static final PacketType<AreaTeleportSelect.MarkPacket> AREA_TELEPORT_SELECT_MARK =
            PACKET_TYPES.serverbound("area_teleport_select_mark", AreaTeleportSelect.MarkPacket.class, () -> AreaTeleportSelect.MarkPacket.CODEC);
    public static final PacketType<AreaTeleportSelect.SyncPacket> AREA_TELEPORT_SYNC =
            PACKET_TYPES.clientbound("area_teleport_sync", AreaTeleportSelect.SyncPacket.class, () -> AreaTeleportSelect.SyncPacket.CODEC);
    public static final PacketType<AreaTeleportSetup.MarkPacket> AREA_TELEPORT_SETUP_MARK =
            PACKET_TYPES.serverbound("area_teleport_setup_mark", AreaTeleportSetup.MarkPacket.class, () -> AreaTeleportSetup.MarkPacket.CODEC);
    public static final PacketType<AreaTeleportStart.RunPacket> AREA_TELEPORT_START_RUN =
            PACKET_TYPES.serverbound("area_teleport_start_run", AreaTeleportStart.RunPacket.class, () -> AreaTeleportStart.RunPacket.CODEC);
    public static final PacketType<Flashing.TogglePacket> FLASHING_TOGGLE =
            PACKET_TYPES.serverbound("flashing_toggle", Flashing.TogglePacket.class, () -> Flashing.TogglePacket.CODEC);
    public static final PacketType<Flashing.DashPacket> FLASHING_DASH =
            PACKET_TYPES.serverbound("flashing_dash", Flashing.DashPacket.class, () -> Flashing.DashPacket.CODEC);
    public static final PacketType<DefensiveTeleport.TogglePacket> DEFENSIVE_TELEPORT_TOGGLE =
            PACKET_TYPES.serverbound("defensive_teleport_toggle", DefensiveTeleport.TogglePacket.class, () -> DefensiveTeleport.TogglePacket.CODEC);
    public static final PacketType<ChunkLeapPackets.ViewRequestPacket> CHUNK_LEAP_VIEW_REQUEST =
            PACKET_TYPES.serverbound("chunk_leap_view_request", ChunkLeapPackets.ViewRequestPacket.class, () -> ChunkLeapPackets.ViewRequestPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.ViewReleasePacket> CHUNK_LEAP_VIEW_RELEASE =
            PACKET_TYPES.serverbound("chunk_leap_view_release", ChunkLeapPackets.ViewReleasePacket.class, () -> ChunkLeapPackets.ViewReleasePacket.CODEC);
    public static final PacketType<ChunkLeapPackets.SwapRequestPacket> CHUNK_LEAP_SWAP =
            PACKET_TYPES.serverbound("chunk_leap_swap", ChunkLeapPackets.SwapRequestPacket.class, () -> ChunkLeapPackets.SwapRequestPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.EntityTeleportPacket> CHUNK_LEAP_ENTITY_TELEPORT =
            PACKET_TYPES.serverbound("chunk_leap_entity_teleport", ChunkLeapPackets.EntityTeleportPacket.class, () -> ChunkLeapPackets.EntityTeleportPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.TilesPacket> CHUNK_LEAP_TILES =
            PACKET_TYPES.clientbound("chunk_leap_tiles", ChunkLeapPackets.TilesPacket.class, () -> ChunkLeapPackets.TilesPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.EntitiesPacket> CHUNK_LEAP_ENTITIES =
            PACKET_TYPES.clientbound("chunk_leap_entities", ChunkLeapPackets.EntitiesPacket.class, () -> ChunkLeapPackets.EntitiesPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.SwapResultPacket> CHUNK_LEAP_SWAP_RESULT =
            PACKET_TYPES.clientbound("chunk_leap_swap_result", ChunkLeapPackets.SwapResultPacket.class, () -> ChunkLeapPackets.SwapResultPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.TeleportResultPacket> CHUNK_LEAP_TELEPORT_RESULT =
            PACKET_TYPES.clientbound("chunk_leap_teleport_result", ChunkLeapPackets.TeleportResultPacket.class, () -> ChunkLeapPackets.TeleportResultPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.ViewStatusPacket> CHUNK_LEAP_VIEW_STATUS =
            PACKET_TYPES.clientbound("chunk_leap_view_status", ChunkLeapPackets.ViewStatusPacket.class, () -> ChunkLeapPackets.ViewStatusPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.PreloadStatusPacket> CHUNK_LEAP_PRELOAD_STATUS =
            PACKET_TYPES.clientbound("chunk_leap_preload_status", ChunkLeapPackets.PreloadStatusPacket.class, () -> ChunkLeapPackets.PreloadStatusPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.InspectRequestPacket> CHUNK_LEAP_INSPECT_REQUEST =
            PACKET_TYPES.serverbound("chunk_leap_inspect_request", ChunkLeapPackets.InspectRequestPacket.class, () -> ChunkLeapPackets.InspectRequestPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.InspectResultPacket> CHUNK_LEAP_INSPECT_RESULT =
            PACKET_TYPES.clientbound("chunk_leap_inspect_result", ChunkLeapPackets.InspectResultPacket.class, () -> ChunkLeapPackets.InspectResultPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.PlayerTeleportPacket> CHUNK_LEAP_PLAYER_TELEPORT =
            PACKET_TYPES.serverbound("chunk_leap_player_teleport", ChunkLeapPackets.PlayerTeleportPacket.class, () -> ChunkLeapPackets.PlayerTeleportPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.GodViewRequestPacket> CHUNK_LEAP_GOD_VIEW_REQUEST =
            PACKET_TYPES.serverbound("chunk_leap_god_view_request", ChunkLeapPackets.GodViewRequestPacket.class, () -> ChunkLeapPackets.GodViewRequestPacket.CODEC);
    public static final PacketType<ChunkLeapPackets.GodViewStatusPacket> CHUNK_LEAP_GOD_VIEW_STATUS =
            PACKET_TYPES.clientbound("chunk_leap_god_view_status", ChunkLeapPackets.GodViewStatusPacket.class, () -> ChunkLeapPackets.GodViewStatusPacket.CODEC);
    public static final PacketType<DirStrike.ActionPacket> DIR_STRIKE =
            PACKET_TYPES.serverbound("dir_strike", DirStrike.ActionPacket.class, () -> DirStrike.ActionPacket.CODEC);
    public static final PacketType<DirStrikeVisualPacket> DIR_STRIKE_VISUAL =
            PACKET_TYPES.clientbound("dir_strike_visual", DirStrikeVisualPacket.class, () -> DirStrikeVisualPacket.CODEC);
    public static final PacketType<SpawnVfxGraphPacket> SPAWN_VFX_GRAPH =
            PACKET_TYPES.clientbound("spawn_vfx_graph", SpawnVfxGraphPacket.class, () -> SpawnVfxGraphPacket.CODEC);
    public static final PacketType<SkillVfxPacket> SKILL_VFX =
            PACKET_TYPES.clientbound("skill_vfx", SkillVfxPacket.class, () -> SkillVfxPacket.CODEC);
    public static final PacketType<VectorBlast.UsePacket> VECTOR_BLAST_USE =
            PACKET_TYPES.serverbound("vector_blast_use", VectorBlast.UsePacket.class, () -> VectorBlast.UsePacket.CODEC);
    public static final PacketType<KineticEnergyApplied.TogglePacket> KINETIC_ENERGY_APPLIED_TOGGLE =
            PACKET_TYPES.serverbound("kinetic_energy_applied_toggle", KineticEnergyApplied.TogglePacket.class, () -> KineticEnergyApplied.TogglePacket.CODEC);
    public static final PacketType<KineticEnergyApplied.ToggleShockwavePacket> KINETIC_ENERGY_APPLIED_SHOCKWAVE_TOGGLE =
            PACKET_TYPES.serverbound("kinetic_energy_applied_shockwave_toggle", KineticEnergyApplied.ToggleShockwavePacket.class, () -> KineticEnergyApplied.ToggleShockwavePacket.CODEC);
    public static final PacketType<KineticEnergyApplied.CycleImpactLevelPacket> KINETIC_ENERGY_APPLIED_IMPACT_LEVEL =
            PACKET_TYPES.serverbound("kinetic_energy_applied_impact_level", KineticEnergyApplied.CycleImpactLevelPacket.class, () -> KineticEnergyApplied.CycleImpactLevelPacket.CODEC);
    public static final PacketType<KineticEnergyApplied.SetBlockDropsPacket> KINETIC_ENERGY_APPLIED_BLOCK_DROPS_SET =
            PACKET_TYPES.serverbound("kinetic_energy_applied_block_drops_set", KineticEnergyApplied.SetBlockDropsPacket.class, () -> KineticEnergyApplied.SetBlockDropsPacket.CODEC);
    public static final PacketType<KineticEnergyApplied.AttackWavePacket> KINETIC_ENERGY_APPLIED_ATTACK_WAVE =
            PACKET_TYPES.serverbound("kinetic_energy_applied_attack_wave", KineticEnergyApplied.AttackWavePacket.class, () -> KineticEnergyApplied.AttackWavePacket.CODEC);
    public static final PacketType<KineticThrow.StartPacket> KINETIC_THROW_START =
            PACKET_TYPES.serverbound("kinetic_throw_start", KineticThrow.StartPacket.class, () -> KineticThrow.StartPacket.CODEC);
    public static final PacketType<KineticThrow.ReleasePacket> KINETIC_THROW_RELEASE =
            PACKET_TYPES.serverbound("kinetic_throw_release", KineticThrow.ReleasePacket.class, () -> KineticThrow.ReleasePacket.CODEC);
    public static final PacketType<KineticThrow.ThrowPacket> KINETIC_THROW_THROW =
            PACKET_TYPES.serverbound("kinetic_throw_throw", KineticThrow.ThrowPacket.class, () -> KineticThrow.ThrowPacket.CODEC);
    public static final PacketType<VectorReflection.TogglePacket> VECTOR_REFLECTION_TOGGLE =
            PACKET_TYPES.serverbound("vector_reflection_toggle", VectorReflection.TogglePacket.class, () -> VectorReflection.TogglePacket.CODEC);
    public static final PacketType<ReflectionFilter.RequestPacket> REFLECTION_FILTER_REQUEST =
            PACKET_TYPES.serverbound("reflection_filter_request", ReflectionFilter.RequestPacket.class, () -> ReflectionFilter.RequestPacket.CODEC);
    public static final PacketType<ReflectionFilter.UpdatePacket> REFLECTION_FILTER_UPDATE =
            PACKET_TYPES.serverbound("reflection_filter_update", ReflectionFilter.UpdatePacket.class, () -> ReflectionFilter.UpdatePacket.CODEC);
    public static final PacketType<ReflectionFilter.RestoreFieldPacket> REFLECTION_FILTER_RESTORE_FIELD =
            PACKET_TYPES.serverbound("reflection_filter_restore_field", ReflectionFilter.RestoreFieldPacket.class, () -> ReflectionFilter.RestoreFieldPacket.CODEC);
    public static final PacketType<ReflectionTags.ActionPacket> REFLECTION_TAG_ACTION =
            PACKET_TYPES.serverbound("reflection_tag_action", ReflectionTags.ActionPacket.class, () -> ReflectionTags.ActionPacket.CODEC);
    public static final PacketType<ReflectionTags.SyncPacket> REFLECTION_TAG_SYNC =
            PACKET_TYPES.clientbound("reflection_tag_sync", ReflectionTags.SyncPacket.class, () -> ReflectionTags.SyncPacket.CODEC);
    public static final PacketType<ReflectionFilter.SyncPacket> REFLECTION_FILTER_SYNC =
            PACKET_TYPES.clientbound("reflection_filter_sync", ReflectionFilter.SyncPacket.class, () -> ReflectionFilter.SyncPacket.CODEC);
    public static final PacketType<BlackWing.TogglePacket> BLACK_WING_TOGGLE =
            PACKET_TYPES.serverbound("black_wing_toggle", BlackWing.TogglePacket.class, () -> BlackWing.TogglePacket.CODEC);
    public static final PacketType<BlackWing.ControlPacket> BLACK_WING_CONTROL =
            PACKET_TYPES.serverbound("black_wing_control_v2", BlackWing.ControlPacket.class, () -> BlackWing.ControlPacket.CODEC);
    public static final PacketType<WhiteWing.TogglePacket> WHITE_WING_TOGGLE =
            PACKET_TYPES.serverbound("white_wing_toggle", WhiteWing.TogglePacket.class, () -> WhiteWing.TogglePacket.CODEC);
    public static final PacketType<WhiteWing.ControlPacket> WHITE_WING_CONTROL =
            PACKET_TYPES.serverbound("white_wing_control_v2", WhiteWing.ControlPacket.class, () -> WhiteWing.ControlPacket.CODEC);
    public static final PacketType<PlatinumWing.TogglePacket> PLATINUM_WING_TOGGLE =
            PACKET_TYPES.serverbound("platinum_wing_toggle", PlatinumWing.TogglePacket.class, () -> PlatinumWing.TogglePacket.CODEC);
    public static final PacketType<PlatinumWing.ControlPacket> PLATINUM_WING_CONTROL =
            PACKET_TYPES.serverbound("platinum_wing_control", PlatinumWing.ControlPacket.class, () -> PlatinumWing.ControlPacket.CODEC);
    public static final PacketType<PlayerLeftClickSwingPacket> PLAYER_LEFT_CLICK_SWING =
            PACKET_TYPES.serverbound("player_left_click_swing", PlayerLeftClickSwingPacket.class, () -> PlayerLeftClickSwingPacket.CODEC);
    public static final PacketType<MagneticHookActionPacket> MAGNETIC_HOOK_ACTION =
            PACKET_TYPES.serverbound("magnetic_hook_action", MagneticHookActionPacket.class, () -> MagneticHookActionPacket.CODEC);
    public static final PacketType<AdvancedWingSweepPacket> ADVANCED_WING_SWEEP =
            PACKET_TYPES.clientbound("advanced_wing_sweep", AdvancedWingSweepPacket.class, () -> AdvancedWingSweepPacket.CODEC);
    public static final PacketType<BlackWingAttackPacket> BLACK_WING_ATTACK =
            PACKET_TYPES.clientbound("black_wing_attack_v2", BlackWingAttackPacket.class, () -> BlackWingAttackPacket.CODEC);
    public static final PacketType<BlackWingStatePacket> BLACK_WING_STATE =
            PACKET_TYPES.clientbound("black_wing_state_v1", BlackWingStatePacket.class, () -> BlackWingStatePacket.CODEC);
    public static final PacketType<AdvancedWingTransitionPacket> ADVANCED_WING_TRANSITION =
            PACKET_TYPES.clientbound("advanced_wing_transition", AdvancedWingTransitionPacket.class, () -> AdvancedWingTransitionPacket.CODEC);
    public static final PacketType<VectorDefenseFeedbackPacket> VECTOR_DEFENSE_FEEDBACK =
            PACKET_TYPES.clientbound("vector_defense_feedback", VectorDefenseFeedbackPacket.class, () -> VectorDefenseFeedbackPacket.CODEC);
    public static final PacketType<PlatinumWing.ExecutionVisualPacket> PLATINUM_WING_EXECUTION_VISUAL =
            PACKET_TYPES.clientbound("platinum_wing_execution_visual", PlatinumWing.ExecutionVisualPacket.class, () -> PlatinumWing.ExecutionVisualPacket.CODEC);
    public static final PacketType<CrossingTheAbyss.TogglePacket> CROSSING_THE_ABYSS_TOGGLE =
            PACKET_TYPES.serverbound("crossing_the_abyss_toggle", CrossingTheAbyss.TogglePacket.class, () -> CrossingTheAbyss.TogglePacket.CODEC);
    public static final PacketType<FriendlyFireSetting.SetPacket> FRIENDLY_FIRE_SET =
            PACKET_TYPES.serverbound("friendly_fire_set", FriendlyFireSetting.SetPacket.class, () -> FriendlyFireSetting.SetPacket.CODEC);
    public static final PacketType<PvpSetting.SetPacket> PVP_SET =
            PACKET_TYPES.serverbound("pvp_set", PvpSetting.SetPacket.class, () -> PvpSetting.SetPacket.CODEC);
    public static final PacketType<PvpSetting.StatePacket> PVP_STATE =
            PACKET_TYPES.clientbound("pvp_state", PvpSetting.StatePacket.class, () -> PvpSetting.StatePacket.CODEC);
    public static final PacketType<DestroyBlocksSetting.SetPacket> DESTROY_BLOCKS_SET =
            PACKET_TYPES.serverbound("destroy_blocks_set", DestroyBlocksSetting.SetPacket.class, () -> DestroyBlocksSetting.SetPacket.CODEC);
    public static final PacketType<DestroyBlocksSetting.SetSkillPacket> DESTROY_BLOCKS_SKILL_SET =
            PACKET_TYPES.serverbound("destroy_blocks_skill_set", DestroyBlocksSetting.SetSkillPacket.class, () -> DestroyBlocksSetting.SetSkillPacket.CODEC);
    public static final PacketType<BloodflowReverse.ReverseBloodflowPacket> REVERSE_BLOODFLOW =
            PACKET_TYPES.serverbound("reverse_bloodflow", BloodflowReverse.ReverseBloodflowPacket.class, () -> BloodflowReverse.ReverseBloodflowPacket.CODEC);
    public static final PacketType<CurrentRecharge.StartPacket> CURRENT_RECHARGE_START =
            PACKET_TYPES.serverbound("current_recharge_start", CurrentRecharge.StartPacket.class, () -> CurrentRecharge.StartPacket.CODEC);
    public static final PacketType<CurrentRecharge.StopPacket> CURRENT_RECHARGE_STOP =
            PACKET_TYPES.serverbound("current_recharge_stop", CurrentRecharge.StopPacket.class, () -> CurrentRecharge.StopPacket.CODEC);
    public static final PacketType<ElectricalContact.TogglePacket> ELECTRICAL_CONTACT_TOGGLE =
            PACKET_TYPES.serverbound("electrical_contact_toggle", ElectricalContact.TogglePacket.class, () -> ElectricalContact.TogglePacket.CODEC);
    public static final PacketType<VectorDeviation.TogglePacket> VECTOR_DEVIATION_TOGGLE =
            PACKET_TYPES.serverbound("vector_deviation_toggle", VectorDeviation.TogglePacket.class, () -> VectorDeviation.TogglePacket.CODEC);
    public static final PacketType<SpatialSynergy.TogglePacket> SPATIAL_SYNERGY_TOGGLE =
            PACKET_TYPES.serverbound("spatial_synergy_toggle", SpatialSynergy.TogglePacket.class, () -> SpatialSynergy.TogglePacket.CODEC);
    public static final PacketType<PlasmaGeneration.StartPacket> PLASMA_GENERATION_START =
            PACKET_TYPES.serverbound("plasma_generation_start", PlasmaGeneration.StartPacket.class, () -> PlasmaGeneration.StartPacket.CODEC);
    public static final PacketType<PlasmaGeneration.ReleasePacket> PLASMA_GENERATION_RELEASE =
            PACKET_TYPES.serverbound("plasma_generation_release", PlasmaGeneration.ReleasePacket.class, () -> PlasmaGeneration.ReleasePacket.CODEC);
    public static final PacketType<ThunderLance.StartPacket> THUNDER_LANCE_START =
            PACKET_TYPES.serverbound("thunder_lance_start", ThunderLance.StartPacket.class, () -> ThunderLance.StartPacket.CODEC);
    public static final PacketType<ThunderLance.QuickPacket> THUNDER_LANCE_QUICK =
            PACKET_TYPES.serverbound("thunder_lance_quick", ThunderLance.QuickPacket.class, () -> ThunderLance.QuickPacket.CODEC);
    public static final PacketType<MiningBeam.StartPacket> MINING_BEAM_START =
            PACKET_TYPES.serverbound("mining_beam_start", MiningBeam.StartPacket.class, () -> MiningBeam.StartPacket.CODEC);
    public static final PacketType<MiningBeam.StopPacket> MINING_BEAM_STOP =
            PACKET_TYPES.serverbound("mining_beam_stop", MiningBeam.StopPacket.class, () -> MiningBeam.StopPacket.CODEC);
    public static final PacketType<LightShield.StartPacket> LIGHT_SHIELD_START =
            PACKET_TYPES.serverbound("light_shield_start", LightShield.StartPacket.class, () -> LightShield.StartPacket.CODEC);
    public static final PacketType<LightShield.StopPacket> LIGHT_SHIELD_STOP =
            PACKET_TYPES.serverbound("light_shield_stop", LightShield.StopPacket.class, () -> LightShield.StopPacket.CODEC);
    public static final PacketType<ParticleWaveCannon.StartPacket> PARTICLE_WAVE_CANNON_START =
            PACKET_TYPES.serverbound("particle_wave_cannon_start", ParticleWaveCannon.StartPacket.class, () -> ParticleWaveCannon.StartPacket.CODEC);
    public static final PacketType<ParticleWaveCannon.StopPacket> PARTICLE_WAVE_CANNON_STOP =
            PACKET_TYPES.serverbound("particle_wave_cannon_stop", ParticleWaveCannon.StopPacket.class, () -> ParticleWaveCannon.StopPacket.CODEC);
    public static final PacketType<AutoCruiseBeamCannon.TogglePacket> AUTO_CRUISE_BEAM_CANNON_TOGGLE =
            PACKET_TYPES.serverbound("auto_cruise_beam_cannon_toggle", AutoCruiseBeamCannon.TogglePacket.class, () -> AutoCruiseBeamCannon.TogglePacket.CODEC);
    public static final PacketType<PiercingTeleportation.TeleportPacket> PIERCING_TELEPORTATION_TELEPORT =
            PACKET_TYPES.serverbound("piercing_teleportation_teleport", PiercingTeleportation.TeleportPacket.class, () -> PiercingTeleportation.TeleportPacket.CODEC);
    public static final PacketType<LightningNova.ActivatePacket> LIGHTNING_NOVA_ACTIVATE_P4 =
            PACKET_TYPES.serverbound("lightning_nova_activate_p4", LightningNova.ActivatePacket.class, () -> LightningNova.ActivatePacket.CODEC);
    public static final PacketType<Cloudroom.TogglePacket> CLOUDROOM_TOGGLE =
            PACKET_TYPES.serverbound("cloudroom_toggle", Cloudroom.TogglePacket.class, () -> Cloudroom.TogglePacket.CODEC);
    public static final PacketType<JetStrike.DashPacket> JET_STRIKE_DASH =
            PACKET_TYPES.serverbound("jet_strike_dash", JetStrike.DashPacket.class, () -> JetStrike.DashPacket.CODEC);
    public static final PacketType<LightningStorm.ActivatePacket> LIGHTNING_STORM_ACTIVATE =
            PACKET_TYPES.serverbound("lightning_storm_activate", LightningStorm.ActivatePacket.class, () -> LightningStorm.ActivatePacket.CODEC);
    public static final PacketType<SkyStrikeVisualPacket> SKY_STRIKE_VISUAL =
            PACKET_TYPES.clientbound("sky_strike_visual", SkyStrikeVisualPacket.class, () -> SkyStrikeVisualPacket.CODEC);
    public static final PacketType<Disarm.UsePacket> DISARM_USE =
            PACKET_TYPES.serverbound("disarm_use", Disarm.UsePacket.class, () -> Disarm.UsePacket.CODEC);
    public static final PacketType<Shackle.UsePacket> SHACKLE_USE =
            PACKET_TYPES.serverbound("shackle_use", Shackle.UsePacket.class, () -> Shackle.UsePacket.CODEC);
    public static final PacketType<IronSandArsenal.ActionPacket> IRON_SAND_ACTION =
            PACKET_TYPES.serverbound("iron_sand_action", IronSandArsenal.ActionPacket.class, () -> IronSandArsenal.ActionPacket.CODEC);
    public static final PacketType<IronSandArsenal.TogglePacket> IRON_SAND_ARSENAL_TOGGLE =
            PACKET_TYPES.serverbound("iron_sand_arsenal_toggle", IronSandArsenal.TogglePacket.class, () -> IronSandArsenal.TogglePacket.CODEC);
    public static final PacketType<IronSandArsenal.FormSelectPacket> IRON_SAND_ARSENAL_FORM_SELECT =
            PACKET_TYPES.serverbound("iron_sand_arsenal_form_select", IronSandArsenal.FormSelectPacket.class, () -> IronSandArsenal.FormSelectPacket.CODEC);
    public static final PacketType<IronSandArsenal.SweepVisualPacket> IRON_SAND_ARSENAL_SWEEP_VISUAL =
            PACKET_TYPES.clientbound("iron_sand_arsenal_sweep_visual", IronSandArsenal.SweepVisualPacket.class, () -> IronSandArsenal.SweepVisualPacket.CODEC);
    public static final PacketType<IronSandArsenal.DefenseVisualPacket> IRON_SAND_DEFENSE_VISUAL =
            PACKET_TYPES.clientbound("iron_sand_defense_visual", IronSandArsenal.DefenseVisualPacket.class, () -> IronSandArsenal.DefenseVisualPacket.CODEC);
    public static final PacketType<MagneticWeapon.TogglePacket> MAGNETIC_WEAPON_TOGGLE =
            PACKET_TYPES.serverbound("magnetic_weapon_toggle", MagneticWeapon.TogglePacket.class, () -> MagneticWeapon.TogglePacket.CODEC);
    public static final PacketType<Thunderclap.UsePacket> THUNDERCLAP_USE =
            PACKET_TYPES.serverbound("thunderclap_use", Thunderclap.UsePacket.class, () -> Thunderclap.UsePacket.CODEC);
    public static final PacketType<Disintegrate.UsePacket> DISINTEGRATE_USE =
            PACKET_TYPES.serverbound("disintegrate_use", Disintegrate.UsePacket.class, () -> Disintegrate.UsePacket.CODEC);
    public static final PacketType<SpacialExcision.ActivatePacket> SPACIAL_EXCISION_ACTIVATE =
            PACKET_TYPES.serverbound("spacial_excision_activate", SpacialExcision.ActivatePacket.class, () -> SpacialExcision.ActivatePacket.CODEC);
    public static final PacketType<SpacialExcision.SegmentPacket> SPACIAL_EXCISION_SEGMENT =
            PACKET_TYPES.clientbound("spacial_excision_segment", SpacialExcision.SegmentPacket.class, () -> SpacialExcision.SegmentPacket.CODEC);
    public static final PacketType<SpacialExcision.EndPacket> SPACIAL_EXCISION_END =
            PACKET_TYPES.clientbound("spacial_excision_end", SpacialExcision.EndPacket.class, () -> SpacialExcision.EndPacket.CODEC);
    public static final PacketType<AbilityProgramManager.ObserveRunPacket> ABILITY_PROGRAM_OBSERVE_RUN =
            PACKET_TYPES.serverbound("ability_program_observe_run", AbilityProgramManager.ObserveRunPacket.class, () -> AbilityProgramManager.ObserveRunPacket.CODEC);
    public static final PacketType<AbilityProgramManager.RunStatusPacket> ABILITY_PROGRAM_RUN_STATUS =
            PACKET_TYPES.clientbound("ability_program_run_status", AbilityProgramManager.RunStatusPacket.class, () -> AbilityProgramManager.RunStatusPacket.CODEC);
    public static final PacketType<ForcedEvolution.HoldPacket> FORCED_EVOLUTION_HOLD =
            PACKET_TYPES.serverbound("forced_evolution_hold", ForcedEvolution.HoldPacket.class, () -> ForcedEvolution.HoldPacket.CODEC);
    public static final PacketType<ProgramSight.OffsetPacket> ABILITY_PROGRAM_SIGHT =
            PACKET_TYPES.serverbound("ability_program_sight", ProgramSight.OffsetPacket.class, () -> ProgramSight.OffsetPacket.CODEC);
    public static final PacketType<ProgramKeyState.InputPacket> ABILITY_PROGRAM_KEYS =
            PACKET_TYPES.serverbound("ability_program_keys", ProgramKeyState.InputPacket.class, () -> ProgramKeyState.InputPacket.CODEC);
    public static final PacketType<AbilityProgramManager.RequestPacket> ABILITY_PROGRAM_REQUEST =
            PACKET_TYPES.serverbound("ability_program_request", AbilityProgramManager.RequestPacket.class, () -> AbilityProgramManager.RequestPacket.CODEC);
    public static final PacketType<AbilityProgramManager.DismissStarterPacket> ABILITY_PROGRAM_DISMISS_STARTER =
            PACKET_TYPES.serverbound("ability_program_dismiss_starter", AbilityProgramManager.DismissStarterPacket.class, () -> AbilityProgramManager.DismissStarterPacket.CODEC);
    public static final PacketType<AbilityProgramManager.ImportPacket> ABILITY_PROGRAM_IMPORT =
            PACKET_TYPES.serverbound("ability_program_import", AbilityProgramManager.ImportPacket.class, () -> AbilityProgramManager.ImportPacket.CODEC);
    public static final PacketType<AbilityProgramManager.SavePacket> ABILITY_PROGRAM_SAVE =
            PACKET_TYPES.serverbound("ability_program_save", AbilityProgramManager.SavePacket.class, () -> AbilityProgramManager.SavePacket.CODEC);
    public static final PacketType<AbilityProgramManager.ExecutePacket> ABILITY_PROGRAM_EXECUTE =
            PACKET_TYPES.serverbound("ability_program_execute", AbilityProgramManager.ExecutePacket.class, () -> AbilityProgramManager.ExecutePacket.CODEC);
    public static final PacketType<AbilityProgramManager.SyncPacket> ABILITY_PROGRAM_SYNC =
            PACKET_TYPES.clientbound("ability_program_sync", AbilityProgramManager.SyncPacket.class, () -> AbilityProgramManager.SyncPacket.CODEC);
    public static final PacketType<AbilityProgramManager.ResultPacket> ABILITY_PROGRAM_RESULT =
            PACKET_TYPES.clientbound("ability_program_result", AbilityProgramManager.ResultPacket.class, () -> AbilityProgramManager.ResultPacket.CODEC);
    public static final PacketType<KineticThrow.PressPacket> KINETIC_THROW_PRESS =
            PACKET_TYPES.serverbound("kinetic_throw_press", KineticThrow.PressPacket.class, () -> KineticThrow.PressPacket.CODEC);
    public static final PacketType<NativeStructureUsePacket> NATIVE_STRUCTURE_USE =
            PACKET_TYPES.serverbound("native_structure_use", NativeStructureUsePacket.class, () -> NativeStructureUsePacket.CODEC);
    public static final PacketType<NativeStructureMinePacket> NATIVE_STRUCTURE_MINE =
            PACKET_TYPES.serverbound("native_structure_mine", NativeStructureMinePacket.class, () -> NativeStructureMinePacket.CODEC);
    public static final PacketType<NativeStructureUseResultPacket> NATIVE_STRUCTURE_USE_RESULT =
            PACKET_TYPES.clientbound("native_structure_use_result", NativeStructureUseResultPacket.class, () -> NativeStructureUseResultPacket.CODEC);
    public static final PacketType<NativeStructureMiningProgressPacket> NATIVE_STRUCTURE_MINING_PROGRESS =
            PACKET_TYPES.clientbound("native_structure_mining_progress", NativeStructureMiningProgressPacket.class, () -> NativeStructureMiningProgressPacket.CODEC);
    public static final PacketType<SubLevelStatePacket> SUBLEVEL_STATE =
            PACKET_TYPES.clientbound("sublevel_state", SubLevelStatePacket.class, () -> SubLevelStatePacket.CODEC);
    public static final PacketType<SubLevelInteractPacket> SUBLEVEL_INTERACT =
            PACKET_TYPES.serverbound("sublevel_interact", SubLevelInteractPacket.class, () -> SubLevelInteractPacket.CODEC);
    public static final PacketType<SubLevelPosePacket> SUBLEVEL_POSE =
            PACKET_TYPES.clientbound("sublevel_pose", SubLevelPosePacket.class, () -> SubLevelPosePacket.CODEC);
    public static final PacketType<SubLevelPoseBatchPacket> SUBLEVEL_POSE_BATCH =
            PACKET_TYPES.clientbound("sublevel_pose_batch", SubLevelPoseBatchPacket.class, () -> SubLevelPoseBatchPacket.CODEC);
    public static final PacketType<SubLevelMiningPacket> SUBLEVEL_MINING =
            PACKET_TYPES.serverbound("sublevel_mining", SubLevelMiningPacket.class, () -> SubLevelMiningPacket.CODEC);
    public static final PacketType<SubLevelMiningProgressPacket> SUBLEVEL_MINING_PROGRESS =
            PACKET_TYPES.clientbound("sublevel_mining_progress", SubLevelMiningProgressPacket.class, () -> SubLevelMiningProgressPacket.CODEC);
    public static final PacketType<MagneticSupportPacket> MAGNETIC_SUPPORT =
            PACKET_TYPES.clientbound("magnetic_support", MagneticSupportPacket.class, () -> MagneticSupportPacket.CODEC);
    public static final PacketType<ZeroDimensionPoint.UsePacket> ZERO_DIMENSION_POINT_USE =
            PACKET_TYPES.serverbound("zero_dimension_point_use", ZeroDimensionPoint.UsePacket.class, () -> ZeroDimensionPoint.UsePacket.CODEC);
    public static final PacketType<ZeroDimensionTransferPackets.Request> ZERO_DIMENSION_TRANSFER_REQUEST =
            PACKET_TYPES.serverbound("zero_dimension_transfer_request", ZeroDimensionTransferPackets.Request.class, () -> ZeroDimensionTransferPackets.Request.CODEC);
    public static final PacketType<ZeroDimensionTransferPackets.Response> ZERO_DIMENSION_TRANSFER_RESPONSE =
            PACKET_TYPES.clientbound("zero_dimension_transfer_response", ZeroDimensionTransferPackets.Response.class, () -> ZeroDimensionTransferPackets.Response.CODEC);
    public static final PacketType<SkillCastPosePacket> SKILL_CAST_POSE =
            PACKET_TYPES.clientbound("skill_cast_pose", SkillCastPosePacket.class, () -> SkillCastPosePacket.CODEC);
    public static final PacketType<SetMisakaAbilityPacket> SET_MISAKA_ABILITY =
            PACKET_TYPES.serverbound("set_misaka_ability", SetMisakaAbilityPacket.class, () -> SetMisakaAbilityPacket.CODEC);
    public static final PacketType<MisakaEquipmentActionPacket> MISAKA_EQUIPMENT_ACTION =
            PACKET_TYPES.serverbound("misaka_equipment_action", MisakaEquipmentActionPacket.class, () -> MisakaEquipmentActionPacket.CODEC);
    public static final PacketType<MisakaEquipmentStatePacket> MISAKA_EQUIPMENT_STATE =
            PACKET_TYPES.clientbound("misaka_equipment_state", MisakaEquipmentStatePacket.class, () -> MisakaEquipmentStatePacket.CODEC);
    public static final PacketType<SetMisakaWanderStylePacket> SET_MISAKA_WANDER_STYLE =
            PACKET_TYPES.serverbound("set_misaka_wander_style", SetMisakaWanderStylePacket.class, () -> SetMisakaWanderStylePacket.CODEC);
    public static final PacketType<SetMisakaWanderAnchorPacket> SET_MISAKA_WANDER_ANCHOR =
            PACKET_TYPES.serverbound("set_misaka_wander_anchor", SetMisakaWanderAnchorPacket.class, () -> SetMisakaWanderAnchorPacket.CODEC);
    public static final PacketType<SetMisakaNetworkNodePacket> SET_MISAKA_NETWORK_NODE =
            PACKET_TYPES.serverbound("set_misaka_network_node", SetMisakaNetworkNodePacket.class, () -> SetMisakaNetworkNodePacket.CODEC);
    public static final PacketType<TogglePickUpMisakaPacket> TOGGLE_PICK_UP_MISAKA =
            PACKET_TYPES.serverbound("toggle_pick_up_misaka", TogglePickUpMisakaPacket.class, () -> TogglePickUpMisakaPacket.CODEC);
    public static final PacketType<RequestMisakaPanelPacket> REQUEST_MISAKA_PANEL =
            PACKET_TYPES.serverbound("request_misaka_panel", RequestMisakaPanelPacket.class, () -> RequestMisakaPanelPacket.CODEC);
    public static final PacketType<MisakaSisterHandInteractPacket> MISAKA_SISTER_HAND_INTERACT =
            PACKET_TYPES.serverbound("misaka_sister_hand_interact", MisakaSisterHandInteractPacket.class, () -> MisakaSisterHandInteractPacket.CODEC);
    public static final PacketType<MisakaPanelDataPacket> MISAKA_PANEL_DATA =
            PACKET_TYPES.clientbound("misaka_panel_data", MisakaPanelDataPacket.class, () -> MisakaPanelDataPacket.CODEC);
    public static final PacketType<MisakaOrbitalChargePacket> MISAKA_ORBITAL_CHARGE =
            PACKET_TYPES.clientbound("misaka_orbital_charge", MisakaOrbitalChargePacket.class, () -> MisakaOrbitalChargePacket.CODEC);
    public static final PacketType<MisakaTrackingPacket> MISAKA_TRACKING =
            PACKET_TYPES.clientbound("misaka_tracking", MisakaTrackingPacket.class, () -> MisakaTrackingPacket.CODEC);
    public static final PacketType<RequestMisakaNetManagePacket> REQUEST_MISAKA_NET_MANAGE =
            PACKET_TYPES.serverbound("request_misaka_net_manage", RequestMisakaNetManagePacket.class, () -> RequestMisakaNetManagePacket.CODEC);
    public static final PacketType<MisakaNetManageDataPacket> MISAKA_NET_MANAGE_DATA =
            PACKET_TYPES.clientbound("misaka_net_manage_data", MisakaNetManageDataPacket.class, () -> MisakaNetManageDataPacket.CODEC);
    public static final PacketType<SetMisakaNetworkAllocationPacket> SET_MISAKA_NETWORK_ALLOCATION =
            PACKET_TYPES.serverbound("set_misaka_network_allocation", SetMisakaNetworkAllocationPacket.class, () -> SetMisakaNetworkAllocationPacket.CODEC);
    public static final PacketType<MisakaDeviceQuotaSyncPacket> MISAKA_DEVICE_QUOTA_SYNC =
            PACKET_TYPES.clientbound("misaka_device_quota_sync", MisakaDeviceQuotaSyncPacket.class, () -> MisakaDeviceQuotaSyncPacket.CODEC);
    public static final PacketType<SetMisakaDeviceAllocationPacket> SET_MISAKA_DEVICE_ALLOCATION =
            PACKET_TYPES.serverbound("set_misaka_device_allocation", SetMisakaDeviceAllocationPacket.class, () -> SetMisakaDeviceAllocationPacket.CODEC);
    public static final PacketType<RenameMisakaNetworkPacket> RENAME_MISAKA_NETWORK =
            PACKET_TYPES.serverbound("rename_misaka_network", RenameMisakaNetworkPacket.class, () -> RenameMisakaNetworkPacket.CODEC);
    public static final PacketType<MisakaEquipmentChargingPacket> MISAKA_EQUIPMENT_CHARGING =
            PACKET_TYPES.serverbound("misaka_equipment_charging", MisakaEquipmentChargingPacket.class, () -> MisakaEquipmentChargingPacket.CODEC);
    public static final PacketType<MisakaEquipmentEnergyPacket> MISAKA_EQUIPMENT_ENERGY =
            PACKET_TYPES.clientbound("misaka_equipment_energy", MisakaEquipmentEnergyPacket.class, () -> MisakaEquipmentEnergyPacket.CODEC);
    public static final PacketType<SetMisakaNetworkPermissionPacket> SET_MISAKA_NETWORK_PERMISSION =
            PACKET_TYPES.serverbound("set_misaka_network_permission", SetMisakaNetworkPermissionPacket.class, () -> SetMisakaNetworkPermissionPacket.CODEC);
    public static final PacketType<DisconnectMisakaFromNetworkPacket> DISCONNECT_MISAKA_FROM_NETWORK =
            PACKET_TYPES.serverbound("disconnect_misaka_from_network", DisconnectMisakaFromNetworkPacket.class, () -> DisconnectMisakaFromNetworkPacket.CODEC);
    public static final PacketType<TransferDeviceOwnerPacket> TRANSFER_DEVICE_OWNER =
            PACKET_TYPES.serverbound("transfer_device_owner", TransferDeviceOwnerPacket.class, () -> TransferDeviceOwnerPacket.CODEC);
    public static final PacketType<PainSuppression.TogglePacket> PAIN_SUPPRESSION_TOGGLE =
            PACKET_TYPES.serverbound("pain_suppression_toggle", PainSuppression.TogglePacket.class, () -> PainSuppression.TogglePacket.CODEC);
    public static final PacketType<DarkmatterShaping.CastPacket> DARKMATTER_SHAPING_CAST =
            PACKET_TYPES.serverbound("darkmatter_shaping_cast", DarkmatterShaping.CastPacket.class, () -> DarkmatterShaping.CastPacket.CODEC);
    public static final PacketType<DarkmatterShaping.ResultPacket> DARKMATTER_SHAPING_RESULT =
            PACKET_TYPES.clientbound("darkmatter_shaping_result", DarkmatterShaping.ResultPacket.class, () -> DarkmatterShaping.ResultPacket.CODEC);
    public static final PacketType<SyncDarkmatterStatePacket> SYNC_DARKMATTER_STATE =
            PACKET_TYPES.clientbound("sync_darkmatter_state", SyncDarkmatterStatePacket.class, () -> SyncDarkmatterStatePacket.CODEC);
    public static final PacketType<DarkmatterGeneration.ControlPacket> DARKMATTER_GENERATION_CONTROL =
            PACKET_TYPES.serverbound("darkmatter_generation_control", DarkmatterGeneration.ControlPacket.class, () -> DarkmatterGeneration.ControlPacket.CODEC);
    public static final PacketType<DarkmatterPhaseTuning.ControlPacket> DARKMATTER_PHASE_TUNING_CONTROL =
            PACKET_TYPES.serverbound("darkmatter_phase_tuning_control", DarkmatterPhaseTuning.ControlPacket.class, () -> DarkmatterPhaseTuning.ControlPacket.CODEC);
    public static final PacketType<DarkmatterDisassemble.CastPacket> DARKMATTER_DISASSEMBLE_CAST =
            PACKET_TYPES.serverbound("darkmatter_disassemble_cast", DarkmatterDisassemble.CastPacket.class, () -> DarkmatterDisassemble.CastPacket.CODEC);
    public static final PacketType<DarkmatterCut.CastPacket> DARKMATTER_CUT_CAST =
            PACKET_TYPES.serverbound("darkmatter_cut_cast", DarkmatterCut.CastPacket.class, () -> DarkmatterCut.CastPacket.CODEC);
    public static final PacketType<DarkmatterRadiation.StartPacket> DARKMATTER_RADIATION_START =
            PACKET_TYPES.serverbound("darkmatter_radiation_start", DarkmatterRadiation.StartPacket.class, () -> DarkmatterRadiation.StartPacket.CODEC);
    public static final PacketType<DarkmatterRadiation.StopPacket> DARKMATTER_RADIATION_STOP =
            PACKET_TYPES.serverbound("darkmatter_radiation_stop", DarkmatterRadiation.StopPacket.class, () -> DarkmatterRadiation.StopPacket.CODEC);
    public static final PacketType<DarkmatterRepair.TogglePacket> DARKMATTER_REPAIR_TOGGLE =
            PACKET_TYPES.serverbound("darkmatter_repair_toggle", DarkmatterRepair.TogglePacket.class, () -> DarkmatterRepair.TogglePacket.CODEC);
    public static final PacketType<DarkmatterCreation.CastPacket> DARKMATTER_CREATION_CAST =
            PACKET_TYPES.serverbound("darkmatter_creation_cast", DarkmatterCreation.CastPacket.class, () -> DarkmatterCreation.CastPacket.CODEC);
    public static final PacketType<DarkmatterCreation.EditorRequestPacket> DARKMATTER_CREATION_EDITOR_REQUEST =
            PACKET_TYPES.serverbound("darkmatter_creation_editor_request", DarkmatterCreation.EditorRequestPacket.class, () -> DarkmatterCreation.EditorRequestPacket.CODEC);
    public static final PacketType<DarkmatterCreation.SaveBlueprintPacket> DARKMATTER_CREATION_SAVE =
            PACKET_TYPES.serverbound("darkmatter_creation_save", DarkmatterCreation.SaveBlueprintPacket.class, () -> DarkmatterCreation.SaveBlueprintPacket.CODEC);
    public static final PacketType<DarkmatterCreation.SummonPacket> DARKMATTER_CREATION_SUMMON =
            PACKET_TYPES.serverbound("darkmatter_creation_summon", DarkmatterCreation.SummonPacket.class, () -> DarkmatterCreation.SummonPacket.CODEC);
    public static final PacketType<DarkmatterCreation.DismantlePacket> DARKMATTER_CREATION_DISMANTLE =
            PACKET_TYPES.serverbound("darkmatter_creation_dismantle", DarkmatterCreation.DismantlePacket.class, () -> DarkmatterCreation.DismantlePacket.CODEC);
    public static final PacketType<DarkmatterCreation.EditorSnapshotPacket> DARKMATTER_CREATION_EDITOR_SNAPSHOT =
            PACKET_TYPES.clientbound("darkmatter_creation_editor_snapshot", DarkmatterCreation.EditorSnapshotPacket.class, () -> DarkmatterCreation.EditorSnapshotPacket.CODEC);
    public static final PacketType<DarkmatterCreation.RosterDeltaPacket> DARKMATTER_CREATION_ROSTER_DELTA =
            PACKET_TYPES.clientbound("darkmatter_creation_roster_delta", DarkmatterCreation.RosterDeltaPacket.class, () -> DarkmatterCreation.RosterDeltaPacket.CODEC);
    public static final PacketType<DarkmatterCreation.SummonResultPacket> DARKMATTER_CREATION_SUMMON_RESULT =
            PACKET_TYPES.clientbound("darkmatter_creation_summon_result", DarkmatterCreation.SummonResultPacket.class, () -> DarkmatterCreation.SummonResultPacket.CODEC);
    public static final PacketType<DarkmatterSixWings.TogglePacket> DARKMATTER_SIX_WINGS_TOGGLE =
            PACKET_TYPES.serverbound("darkmatter_six_wings_toggle", DarkmatterSixWings.TogglePacket.class, () -> DarkmatterSixWings.TogglePacket.CODEC);
    public static final PacketType<TargetMisidentification.UsePacket> TARGET_MISIDENTIFICATION_USE =
            PACKET_TYPES.serverbound("target_misidentification_use", TargetMisidentification.UsePacket.class, () -> TargetMisidentification.UsePacket.CODEC);
    public static final PacketType<MentalIntervention.UsePacket> MENTAL_INTERVENTION_USE =
            PACKET_TYPES.serverbound("mental_intervention_use", MentalIntervention.UsePacket.class, () -> MentalIntervention.UsePacket.CODEC);
    public static final PacketType<MentalStupor.UsePacket> MENTAL_STUPOR_USE =
            PACKET_TYPES.serverbound("mental_stupor_use", MentalStupor.UsePacket.class, () -> MentalStupor.UsePacket.CODEC);
    public static final PacketType<MindDestruction.UsePacket> MIND_DESTRUCTION_USE =
            PACKET_TYPES.serverbound("mind_destruction_use", MindDestruction.UsePacket.class, () -> MindDestruction.UsePacket.CODEC);
    public static final PacketType<MentalResistanceManager.InputPacket> MENTAL_RESISTANCE_INPUT =
            PACKET_TYPES.serverbound("mental_resistance_input", MentalResistanceManager.InputPacket.class, () -> MentalResistanceManager.InputPacket.CODEC);
    public static final PacketType<MentalResistanceManager.StatePacket> MENTAL_RESISTANCE_STATE =
            PACKET_TYPES.clientbound("mental_resistance_state", MentalResistanceManager.StatePacket.class, () -> MentalResistanceManager.StatePacket.CODEC);
    public static final PacketType<ImpressionManipulation.UsePacket> IMPRESSION_MANIPULATION_USE =
            PACKET_TYPES.serverbound("impression_manipulation_use", ImpressionManipulation.UsePacket.class, () -> ImpressionManipulation.UsePacket.CODEC);
    public static final PacketType<CommandPositioning.UsePacket> COMMAND_POSITIONING_USE =
            PACKET_TYPES.serverbound("command_positioning_use", CommandPositioning.UsePacket.class, () -> CommandPositioning.UsePacket.CODEC);
    public static final PacketType<MentalIntrusionManager.TogglePacket> MENTAL_INTRUSION_TOGGLE =
            PACKET_TYPES.serverbound("mental_intrusion_toggle", MentalIntrusionManager.TogglePacket.class, () -> MentalIntrusionManager.TogglePacket.CODEC);
    public static final PacketType<MentalIntrusionManager.DistortionPacket> SENSORY_DISTORTION_TOGGLE =
            PACKET_TYPES.serverbound("sensory_distortion_toggle", MentalIntrusionManager.DistortionPacket.class, () -> MentalIntrusionManager.DistortionPacket.CODEC);
    public static final PacketType<MentalIntrusionManager.ReadyPacket> MENTAL_INTRUSION_READY =
            PACKET_TYPES.serverbound("mental_intrusion_ready", MentalIntrusionManager.ReadyPacket.class, () -> MentalIntrusionManager.ReadyPacket.CODEC);
    public static final PacketType<MentalIntrusionManager.ClientStopPacket> MENTAL_INTRUSION_CLIENT_STOP =
            PACKET_TYPES.serverbound("mental_intrusion_client_stop", MentalIntrusionManager.ClientStopPacket.class, () -> MentalIntrusionManager.ClientStopPacket.CODEC);
    public static final PacketType<MentalIntrusionManager.BeginPacket> MENTAL_INTRUSION_BEGIN =
            PACKET_TYPES.clientbound("mental_intrusion_begin", MentalIntrusionManager.BeginPacket.class, () -> MentalIntrusionManager.BeginPacket.CODEC);
    public static final PacketType<MentalIntrusionManager.EndPacket> MENTAL_INTRUSION_END =
            PACKET_TYPES.clientbound("mental_intrusion_end", MentalIntrusionManager.EndPacket.class, () -> MentalIntrusionManager.EndPacket.CODEC);
    public static final PacketType<MentalIntrusionManager.PerceptionPacket> MENTAL_PERCEPTION_UPDATE =
            PACKET_TYPES.clientbound("mental_perception_update", MentalIntrusionManager.PerceptionPacket.class, () -> MentalIntrusionManager.PerceptionPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.TogglePacket> MENTAL_TAKEOVER_TOGGLE =
            PACKET_TYPES.serverbound("mental_takeover_toggle", PlayerControlSessionManager.TogglePacket.class, () -> PlayerControlSessionManager.TogglePacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.ReadyPacket> MENTAL_TAKEOVER_READY =
            PACKET_TYPES.serverbound("mental_takeover_ready", PlayerControlSessionManager.ReadyPacket.class, () -> PlayerControlSessionManager.ReadyPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.IntentPacket> MENTAL_TAKEOVER_INTENT =
            PACKET_TYPES.serverbound("mental_takeover_intent", PlayerControlSessionManager.IntentPacket.class, () -> PlayerControlSessionManager.IntentPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.InventoryActionPacket> MENTAL_TAKEOVER_INVENTORY_ACTION =
            PACKET_TYPES.serverbound("mental_takeover_inventory_action", PlayerControlSessionManager.InventoryActionPacket.class, () -> PlayerControlSessionManager.InventoryActionPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.StrugglePacket> MENTAL_TAKEOVER_STRUGGLE =
            PACKET_TYPES.serverbound("mental_takeover_struggle", PlayerControlSessionManager.StrugglePacket.class, () -> PlayerControlSessionManager.StrugglePacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.AppliedFramePacket> MENTAL_TAKEOVER_APPLIED =
            PACKET_TYPES.serverbound("mental_takeover_applied", PlayerControlSessionManager.AppliedFramePacket.class, () -> PlayerControlSessionManager.AppliedFramePacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.StopRequestPacket> MENTAL_TAKEOVER_STOP =
            PACKET_TYPES.serverbound("mental_takeover_stop", PlayerControlSessionManager.StopRequestPacket.class, () -> PlayerControlSessionManager.StopRequestPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.BeginPacket> MENTAL_TAKEOVER_BEGIN =
            PACKET_TYPES.clientbound("mental_takeover_begin", PlayerControlSessionManager.BeginPacket.class, () -> PlayerControlSessionManager.BeginPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.AuthorizedFramePacket> MENTAL_TAKEOVER_FRAME =
            PACKET_TYPES.clientbound("mental_takeover_frame", PlayerControlSessionManager.AuthorizedFramePacket.class, () -> PlayerControlSessionManager.AuthorizedFramePacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.StatusPacket> MENTAL_TAKEOVER_STATUS =
            PACKET_TYPES.clientbound("mental_takeover_status", PlayerControlSessionManager.StatusPacket.class, () -> PlayerControlSessionManager.StatusPacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.TargetViewStatePacket> MENTAL_TAKEOVER_TARGET_VIEW =
            PACKET_TYPES.clientbound("mental_takeover_target_view", PlayerControlSessionManager.TargetViewStatePacket.class, () -> PlayerControlSessionManager.TargetViewStatePacket.CODEC);
    public static final PacketType<PlayerControlSessionManager.EndPacket> MENTAL_TAKEOVER_END =
            PACKET_TYPES.clientbound("mental_takeover_end", PlayerControlSessionManager.EndPacket.class, () -> PlayerControlSessionManager.EndPacket.CODEC);
    public static final PacketType<PrecisionOperationManager.RequestPacket> PRECISION_OPERATION_REQUEST =
            PACKET_TYPES.serverbound("precision_operation_request", PrecisionOperationManager.RequestPacket.class, () -> PrecisionOperationManager.RequestPacket.CODEC);
    public static final PacketType<PrecisionOperationManager.SavePacket> PRECISION_OPERATION_SAVE =
            PACKET_TYPES.serverbound("precision_operation_save", PrecisionOperationManager.SavePacket.class, () -> PrecisionOperationManager.SavePacket.CODEC);
    public static final PacketType<PrecisionOperationManager.ExecutePacket> PRECISION_OPERATION_EXECUTE =
            PACKET_TYPES.serverbound("precision_operation_execute", PrecisionOperationManager.ExecutePacket.class, () -> PrecisionOperationManager.ExecutePacket.CODEC);
    public static final PacketType<PrecisionOperationManager.SyncPacket> PRECISION_OPERATION_SYNC =
            PACKET_TYPES.clientbound("precision_operation_sync", PrecisionOperationManager.SyncPacket.class, () -> PrecisionOperationManager.SyncPacket.CODEC);
    public static final PacketType<PrecisionOperationManager.ResultPacket> PRECISION_OPERATION_RESULT =
            PACKET_TYPES.clientbound("precision_operation_result", PrecisionOperationManager.ResultPacket.class, () -> PrecisionOperationManager.ResultPacket.CODEC);
    public static final PacketType<MentaloutRosterPackets.FullStartPacket> MENTALOUT_ROSTER_FULL_START =
            PACKET_TYPES.clientbound("mentalout_roster_full_start", MentaloutRosterPackets.FullStartPacket.class, () -> MentaloutRosterPackets.FullStartPacket.CODEC);
    public static final PacketType<MentaloutRosterPackets.FullChunkPacket> MENTALOUT_ROSTER_FULL_CHUNK =
            PACKET_TYPES.clientbound("mentalout_roster_full_chunk", MentaloutRosterPackets.FullChunkPacket.class, () -> MentaloutRosterPackets.FullChunkPacket.CODEC);
    public static final PacketType<MentaloutRosterPackets.DeltaPacket> MENTALOUT_ROSTER_DELTA =
            PACKET_TYPES.clientbound("mentalout_roster_delta", MentaloutRosterPackets.DeltaPacket.class, () -> MentaloutRosterPackets.DeltaPacket.CODEC);
    public static final PacketType<MentaloutRosterPackets.ClearPacket> MENTALOUT_ROSTER_CLEAR =
            PACKET_TYPES.clientbound("mentalout_roster_clear", MentaloutRosterPackets.ClearPacket.class, () -> MentaloutRosterPackets.ClearPacket.CODEC);
    public static final PacketType<MentaloutRosterPackets.ResyncPacket> MENTALOUT_ROSTER_RESYNC =
            PACKET_TYPES.serverbound("mentalout_roster_resync", MentaloutRosterPackets.ResyncPacket.class, () -> MentaloutRosterPackets.ResyncPacket.CODEC);
    public static final PacketType<WideAreaInterference.EnrollPacket> WIDE_AREA_INTERFERENCE_ENROLL =
            PACKET_TYPES.serverbound("wide_area_interference_enroll", WideAreaInterference.EnrollPacket.class, () -> WideAreaInterference.EnrollPacket.CODEC);
    public static final PacketType<WideAreaInterference.CommandPacket> WIDE_AREA_INTERFERENCE_COMMAND =
            PACKET_TYPES.serverbound("wide_area_interference_command", WideAreaInterference.CommandPacket.class, () -> WideAreaInterference.CommandPacket.CODEC);
    public static final PacketType<WideAreaInterference.FeedbackPacket> WIDE_AREA_INTERFERENCE_FEEDBACK =
            PACKET_TYPES.clientbound("wide_area_interference_feedback", WideAreaInterference.FeedbackPacket.class, () -> WideAreaInterference.FeedbackPacket.CODEC);
    public static final PacketType<DarkmatterVisualPacket> DARKMATTER_VISUAL =
            PACKET_TYPES.clientbound("darkmatter_visual", DarkmatterVisualPacket.class, () -> DarkmatterVisualPacket.CODEC);
    public static final PacketType<DarkmatterPhaseTuning.PresetPacket> DARKMATTER_PHASE_PRESET =
            PACKET_TYPES.serverbound("darkmatter_phase_preset", DarkmatterPhaseTuning.PresetPacket.class, () -> DarkmatterPhaseTuning.PresetPacket.CODEC);
    public static final PacketType<DarkmatterRadiation.TogglePacket> DARKMATTER_RADIATION_TOGGLE =
            PACKET_TYPES.serverbound("darkmatter_radiation_toggle", DarkmatterRadiation.TogglePacket.class, () -> DarkmatterRadiation.TogglePacket.CODEC);
    public static final PacketType<DarkmatterRadiation.ExposurePacket> DARKMATTER_RADIATION_EXPOSURE =
            PACKET_TYPES.clientbound("darkmatter_radiation_exposure", DarkmatterRadiation.ExposurePacket.class, () -> DarkmatterRadiation.ExposurePacket.CODEC);
    public static final PacketType<MentaloutVisualPacket> MENTALOUT_VISUAL =
            PACKET_TYPES.clientbound("mentalout_visual", MentaloutVisualPacket.class, () -> MentaloutVisualPacket.CODEC);

    private PacketTypes() {
    }

    public static void registerChannels(IEventBus bus) {
        SkillDataUpdate.CHANNEL.register(bus);
        TemporalEntityState.CHANNEL.register(bus);
        TemporalReplayState.CHANNEL.register(bus);
        TemporalVisualFields.CHANNEL.register(bus);
        TemporalClockState.CHANNEL.register(bus);
        ControlTerminalPackets.register(bus);
    }
}
