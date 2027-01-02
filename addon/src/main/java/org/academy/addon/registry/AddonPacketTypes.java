package org.academy.addon.registry;

import org.academy.addon.common.darkmatter.network.SyncDarkmatterStatePacket;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterDisassemble;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterGeneration;
import org.academy.addon.common.darkmatter.skills.lv1.DarkmatterShaping;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterCut;
import org.academy.addon.common.darkmatter.skills.lv2.DarkmatterPhaseTuning;
import org.academy.addon.common.darkmatter.skills.lv3.DarkmatterRadiation;
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterCreation;
import org.academy.addon.common.darkmatter.skills.lv4.DarkmatterRepair;
import org.academy.addon.common.darkmatter.skills.lv5.DarkmatterSixWings;
import org.academy.addon.common.mentalout.control.MentalIntrusionManager;
import org.academy.addon.common.mentalout.control.PlayerControlSessionManager;
import org.academy.addon.common.mentalout.network.MentaloutRosterPackets;
import org.academy.addon.common.mentalout.precision.PrecisionOperationManager;
import org.academy.addon.common.mentalout.resistance.MentalResistanceManager;
import org.academy.addon.common.mentalout.skills.lv1.MentalIntervention;
import org.academy.addon.common.mentalout.skills.lv1.TargetMisidentification;
import org.academy.addon.common.mentalout.skills.lv2.MentalStupor;
import org.academy.addon.common.mentalout.skills.lv3.CommandPositioning;
import org.academy.addon.common.mentalout.skills.lv3.ImpressionManipulation;
import org.academy.addon.common.mentalout.skills.lv4.PainSuppression;
import org.academy.addon.common.mentalout.skills.lv5.MindDestruction;
import org.academy.addon.common.mentalout.skills.lv5.WideAreaInterference;
import org.academy.addon.common.network.DarkmatterVisualPacket;
import org.academy.addon.common.network.MentaloutVisualPacket;
import org.misaka.api.common.network.packet.PacketRegistry;
import org.misaka.api.common.network.packet.PacketType;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonPacketTypes {
    public static final PacketRegistry PACKET_TYPES = new PacketRegistry(MOD_ID);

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

    private AddonPacketTypes() {
    }
}
