package org.academy.addon.registry;

import org.academy.addon.common.network.MentaloutVisualPacket;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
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
import org.misaka.api.common.network.packet.PacketType;
import org.misaka.api.common.registries.MisakaNetworkRegistries;

import static org.academy.AcademyCraft.MOD_ID;

public final class AddonPacketTypes {
    public static final DeferredRegister<PacketType<?, ?>> PACKET_TYPES =
            DeferredRegister.create(MisakaNetworkRegistries.Keys.PACKET_TYPES, MOD_ID);

    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PainSuppression.TogglePacket>>
            PAIN_SUPPRESSION_TOGGLE = PACKET_TYPES.register("pain_suppression_toggle",
            () -> new PacketType<>(PainSuppression.TogglePacket.class, PainSuppression.TogglePacket.CODEC));

    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterShaping.CastPacket>>
            DARKMATTER_SHAPING_CAST = PACKET_TYPES.register("darkmatter_shaping_cast",
            () -> new PacketType<>(DarkmatterShaping.CastPacket.class, DarkmatterShaping.CastPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterShaping.ResultPacket>>
            DARKMATTER_SHAPING_RESULT = PACKET_TYPES.register("darkmatter_shaping_result",
            () -> new PacketType<>(DarkmatterShaping.ResultPacket.class, DarkmatterShaping.ResultPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, SyncDarkmatterStatePacket>>
            SYNC_DARKMATTER_STATE = PACKET_TYPES.register("sync_darkmatter_state",
            () -> new PacketType<>(SyncDarkmatterStatePacket.class, SyncDarkmatterStatePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterGeneration.ControlPacket>>
            DARKMATTER_GENERATION_CONTROL = PACKET_TYPES.register("darkmatter_generation_control",
            () -> new PacketType<>(DarkmatterGeneration.ControlPacket.class, DarkmatterGeneration.ControlPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterPhaseTuning.ControlPacket>>
            DARKMATTER_PHASE_TUNING_CONTROL = PACKET_TYPES.register("darkmatter_phase_tuning_control",
            () -> new PacketType<>(DarkmatterPhaseTuning.ControlPacket.class, DarkmatterPhaseTuning.ControlPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterDisassemble.CastPacket>>
            DARKMATTER_DISASSEMBLE_CAST = PACKET_TYPES.register("darkmatter_disassemble_cast",
            () -> new PacketType<>(DarkmatterDisassemble.CastPacket.class, DarkmatterDisassemble.CastPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCut.CastPacket>>
            DARKMATTER_CUT_CAST = PACKET_TYPES.register("darkmatter_cut_cast",
            () -> new PacketType<>(DarkmatterCut.CastPacket.class, DarkmatterCut.CastPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterRadiation.StartPacket>>
            DARKMATTER_RADIATION_START = PACKET_TYPES.register("darkmatter_radiation_start",
            () -> new PacketType<>(DarkmatterRadiation.StartPacket.class, DarkmatterRadiation.StartPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterRadiation.StopPacket>>
            DARKMATTER_RADIATION_STOP = PACKET_TYPES.register("darkmatter_radiation_stop",
            () -> new PacketType<>(DarkmatterRadiation.StopPacket.class, DarkmatterRadiation.StopPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterRepair.TogglePacket>>
            DARKMATTER_REPAIR_TOGGLE = PACKET_TYPES.register("darkmatter_repair_toggle",
            () -> new PacketType<>(DarkmatterRepair.TogglePacket.class, DarkmatterRepair.TogglePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCreation.CastPacket>>
            DARKMATTER_CREATION_CAST = PACKET_TYPES.register("darkmatter_creation_cast",
            () -> new PacketType<>(DarkmatterCreation.CastPacket.class, DarkmatterCreation.CastPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCreation.EditorRequestPacket>>
            DARKMATTER_CREATION_EDITOR_REQUEST = PACKET_TYPES.register("darkmatter_creation_editor_request",
            () -> new PacketType<>(DarkmatterCreation.EditorRequestPacket.class, DarkmatterCreation.EditorRequestPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCreation.SaveBlueprintPacket>>
            DARKMATTER_CREATION_SAVE = PACKET_TYPES.register("darkmatter_creation_save",
            () -> new PacketType<>(DarkmatterCreation.SaveBlueprintPacket.class, DarkmatterCreation.SaveBlueprintPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCreation.SummonPacket>>
            DARKMATTER_CREATION_SUMMON = PACKET_TYPES.register("darkmatter_creation_summon",
            () -> new PacketType<>(DarkmatterCreation.SummonPacket.class, DarkmatterCreation.SummonPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterCreation.DismantlePacket>>
            DARKMATTER_CREATION_DISMANTLE = PACKET_TYPES.register("darkmatter_creation_dismantle",
            () -> new PacketType<>(DarkmatterCreation.DismantlePacket.class, DarkmatterCreation.DismantlePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterCreation.EditorSnapshotPacket>>
            DARKMATTER_CREATION_EDITOR_SNAPSHOT = PACKET_TYPES.register("darkmatter_creation_editor_snapshot",
            () -> new PacketType<>(DarkmatterCreation.EditorSnapshotPacket.class, DarkmatterCreation.EditorSnapshotPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterCreation.RosterDeltaPacket>>
            DARKMATTER_CREATION_ROSTER_DELTA = PACKET_TYPES.register("darkmatter_creation_roster_delta",
            () -> new PacketType<>(DarkmatterCreation.RosterDeltaPacket.class, DarkmatterCreation.RosterDeltaPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterCreation.SummonResultPacket>>
            DARKMATTER_CREATION_SUMMON_RESULT = PACKET_TYPES.register("darkmatter_creation_summon_result",
            () -> new PacketType<>(DarkmatterCreation.SummonResultPacket.class, DarkmatterCreation.SummonResultPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterSixWings.TogglePacket>>
            DARKMATTER_SIX_WINGS_TOGGLE = PACKET_TYPES.register("darkmatter_six_wings_toggle",
            () -> new PacketType<>(DarkmatterSixWings.TogglePacket.class, DarkmatterSixWings.TogglePacket.CODEC));

    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, TargetMisidentification.UsePacket>>
            TARGET_MISIDENTIFICATION_USE = PACKET_TYPES.register("target_misidentification_use",
            () -> new PacketType<>(TargetMisidentification.UsePacket.class, TargetMisidentification.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalIntervention.UsePacket>>
            MENTAL_INTERVENTION_USE = PACKET_TYPES.register("mental_intervention_use",
            () -> new PacketType<>(MentalIntervention.UsePacket.class, MentalIntervention.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalStupor.UsePacket>>
            MENTAL_STUPOR_USE = PACKET_TYPES.register("mental_stupor_use",
            () -> new PacketType<>(MentalStupor.UsePacket.class, MentalStupor.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MindDestruction.UsePacket>>
            MIND_DESTRUCTION_USE = PACKET_TYPES.register("mind_destruction_use",
            () -> new PacketType<>(MindDestruction.UsePacket.class, MindDestruction.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalResistanceManager.InputPacket>>
            MENTAL_RESISTANCE_INPUT = PACKET_TYPES.register("mental_resistance_input",
            () -> new PacketType<>(MentalResistanceManager.InputPacket.class, MentalResistanceManager.InputPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentalResistanceManager.StatePacket>>
            MENTAL_RESISTANCE_STATE = PACKET_TYPES.register("mental_resistance_state",
            () -> new PacketType<>(MentalResistanceManager.StatePacket.class, MentalResistanceManager.StatePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, ImpressionManipulation.UsePacket>>
            IMPRESSION_MANIPULATION_USE = PACKET_TYPES.register("impression_manipulation_use",
            () -> new PacketType<>(ImpressionManipulation.UsePacket.class, ImpressionManipulation.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, CommandPositioning.UsePacket>>
            COMMAND_POSITIONING_USE = PACKET_TYPES.register("command_positioning_use",
            () -> new PacketType<>(CommandPositioning.UsePacket.class, CommandPositioning.UsePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalIntrusionManager.TogglePacket>>
            MENTAL_INTRUSION_TOGGLE = PACKET_TYPES.register("mental_intrusion_toggle",
            () -> new PacketType<>(MentalIntrusionManager.TogglePacket.class, MentalIntrusionManager.TogglePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalIntrusionManager.DistortionPacket>>
            SENSORY_DISTORTION_TOGGLE = PACKET_TYPES.register("sensory_distortion_toggle",
            () -> new PacketType<>(MentalIntrusionManager.DistortionPacket.class, MentalIntrusionManager.DistortionPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalIntrusionManager.ReadyPacket>>
            MENTAL_INTRUSION_READY = PACKET_TYPES.register("mental_intrusion_ready",
            () -> new PacketType<>(MentalIntrusionManager.ReadyPacket.class, MentalIntrusionManager.ReadyPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentalIntrusionManager.ClientStopPacket>>
            MENTAL_INTRUSION_CLIENT_STOP = PACKET_TYPES.register("mental_intrusion_client_stop",
            () -> new PacketType<>(MentalIntrusionManager.ClientStopPacket.class, MentalIntrusionManager.ClientStopPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentalIntrusionManager.BeginPacket>>
            MENTAL_INTRUSION_BEGIN = PACKET_TYPES.register("mental_intrusion_begin",
            () -> new PacketType<>(MentalIntrusionManager.BeginPacket.class, MentalIntrusionManager.BeginPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentalIntrusionManager.EndPacket>>
            MENTAL_INTRUSION_END = PACKET_TYPES.register("mental_intrusion_end",
            () -> new PacketType<>(MentalIntrusionManager.EndPacket.class, MentalIntrusionManager.EndPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentalIntrusionManager.PerceptionPacket>>
            MENTAL_PERCEPTION_UPDATE = PACKET_TYPES.register("mental_perception_update",
            () -> new PacketType<>(MentalIntrusionManager.PerceptionPacket.class, MentalIntrusionManager.PerceptionPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.TogglePacket>>
            MENTAL_TAKEOVER_TOGGLE = PACKET_TYPES.register("mental_takeover_toggle",
            () -> new PacketType<>(PlayerControlSessionManager.TogglePacket.class, PlayerControlSessionManager.TogglePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.ReadyPacket>>
            MENTAL_TAKEOVER_READY = PACKET_TYPES.register("mental_takeover_ready",
            () -> new PacketType<>(PlayerControlSessionManager.ReadyPacket.class, PlayerControlSessionManager.ReadyPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.IntentPacket>>
            MENTAL_TAKEOVER_INTENT = PACKET_TYPES.register("mental_takeover_intent",
            () -> new PacketType<>(PlayerControlSessionManager.IntentPacket.class, PlayerControlSessionManager.IntentPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.InventoryActionPacket>>
            MENTAL_TAKEOVER_INVENTORY_ACTION = PACKET_TYPES.register("mental_takeover_inventory_action",
            () -> new PacketType<>(PlayerControlSessionManager.InventoryActionPacket.class, PlayerControlSessionManager.InventoryActionPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.StrugglePacket>>
            MENTAL_TAKEOVER_STRUGGLE = PACKET_TYPES.register("mental_takeover_struggle",
            () -> new PacketType<>(PlayerControlSessionManager.StrugglePacket.class, PlayerControlSessionManager.StrugglePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.AppliedFramePacket>>
            MENTAL_TAKEOVER_APPLIED = PACKET_TYPES.register("mental_takeover_applied",
            () -> new PacketType<>(PlayerControlSessionManager.AppliedFramePacket.class, PlayerControlSessionManager.AppliedFramePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PlayerControlSessionManager.StopRequestPacket>>
            MENTAL_TAKEOVER_STOP = PACKET_TYPES.register("mental_takeover_stop",
            () -> new PacketType<>(PlayerControlSessionManager.StopRequestPacket.class, PlayerControlSessionManager.StopRequestPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PlayerControlSessionManager.BeginPacket>>
            MENTAL_TAKEOVER_BEGIN = PACKET_TYPES.register("mental_takeover_begin",
            () -> new PacketType<>(PlayerControlSessionManager.BeginPacket.class, PlayerControlSessionManager.BeginPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PlayerControlSessionManager.AuthorizedFramePacket>>
            MENTAL_TAKEOVER_FRAME = PACKET_TYPES.register("mental_takeover_frame",
            () -> new PacketType<>(PlayerControlSessionManager.AuthorizedFramePacket.class, PlayerControlSessionManager.AuthorizedFramePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PlayerControlSessionManager.StatusPacket>>
            MENTAL_TAKEOVER_STATUS = PACKET_TYPES.register("mental_takeover_status",
            () -> new PacketType<>(PlayerControlSessionManager.StatusPacket.class, PlayerControlSessionManager.StatusPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PlayerControlSessionManager.TargetViewStatePacket>>
            MENTAL_TAKEOVER_TARGET_VIEW = PACKET_TYPES.register("mental_takeover_target_view",
            () -> new PacketType<>(PlayerControlSessionManager.TargetViewStatePacket.class, PlayerControlSessionManager.TargetViewStatePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PlayerControlSessionManager.EndPacket>>
            MENTAL_TAKEOVER_END = PACKET_TYPES.register("mental_takeover_end",
            () -> new PacketType<>(PlayerControlSessionManager.EndPacket.class, PlayerControlSessionManager.EndPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PrecisionOperationManager.RequestPacket>>
            PRECISION_OPERATION_REQUEST = PACKET_TYPES.register("precision_operation_request",
            () -> new PacketType<>(PrecisionOperationManager.RequestPacket.class, PrecisionOperationManager.RequestPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PrecisionOperationManager.SavePacket>>
            PRECISION_OPERATION_SAVE = PACKET_TYPES.register("precision_operation_save",
            () -> new PacketType<>(PrecisionOperationManager.SavePacket.class, PrecisionOperationManager.SavePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, PrecisionOperationManager.ExecutePacket>>
            PRECISION_OPERATION_EXECUTE = PACKET_TYPES.register("precision_operation_execute",
            () -> new PacketType<>(PrecisionOperationManager.ExecutePacket.class, PrecisionOperationManager.ExecutePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PrecisionOperationManager.SyncPacket>>
            PRECISION_OPERATION_SYNC = PACKET_TYPES.register("precision_operation_sync",
            () -> new PacketType<>(PrecisionOperationManager.SyncPacket.class, PrecisionOperationManager.SyncPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, PrecisionOperationManager.ResultPacket>>
            PRECISION_OPERATION_RESULT = PACKET_TYPES.register("precision_operation_result",
            () -> new PacketType<>(PrecisionOperationManager.ResultPacket.class, PrecisionOperationManager.ResultPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentaloutRosterPackets.FullStartPacket>>
            MENTALOUT_ROSTER_FULL_START = PACKET_TYPES.register("mentalout_roster_full_start",
            () -> new PacketType<>(MentaloutRosterPackets.FullStartPacket.class, MentaloutRosterPackets.FullStartPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentaloutRosterPackets.FullChunkPacket>>
            MENTALOUT_ROSTER_FULL_CHUNK = PACKET_TYPES.register("mentalout_roster_full_chunk",
            () -> new PacketType<>(MentaloutRosterPackets.FullChunkPacket.class, MentaloutRosterPackets.FullChunkPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentaloutRosterPackets.DeltaPacket>>
            MENTALOUT_ROSTER_DELTA = PACKET_TYPES.register("mentalout_roster_delta",
            () -> new PacketType<>(MentaloutRosterPackets.DeltaPacket.class, MentaloutRosterPackets.DeltaPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentaloutRosterPackets.ClearPacket>>
            MENTALOUT_ROSTER_CLEAR = PACKET_TYPES.register("mentalout_roster_clear",
            () -> new PacketType<>(MentaloutRosterPackets.ClearPacket.class, MentaloutRosterPackets.ClearPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, MentaloutRosterPackets.ResyncPacket>>
            MENTALOUT_ROSTER_RESYNC = PACKET_TYPES.register("mentalout_roster_resync",
            () -> new PacketType<>(MentaloutRosterPackets.ResyncPacket.class, MentaloutRosterPackets.ResyncPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, WideAreaInterference.EnrollPacket>>
            WIDE_AREA_INTERFERENCE_ENROLL = PACKET_TYPES.register("wide_area_interference_enroll",
            () -> new PacketType<>(WideAreaInterference.EnrollPacket.class, WideAreaInterference.EnrollPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, WideAreaInterference.CommandPacket>>
            WIDE_AREA_INTERFERENCE_COMMAND = PACKET_TYPES.register("wide_area_interference_command",
            () -> new PacketType<>(WideAreaInterference.CommandPacket.class, WideAreaInterference.CommandPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, WideAreaInterference.FeedbackPacket>>
            WIDE_AREA_INTERFERENCE_FEEDBACK = PACKET_TYPES.register("wide_area_interference_feedback",
            () -> new PacketType<>(WideAreaInterference.FeedbackPacket.class, WideAreaInterference.FeedbackPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterVisualPacket>>
            DARKMATTER_VISUAL = PACKET_TYPES.register("darkmatter_visual",
            () -> new PacketType<>(DarkmatterVisualPacket.class, DarkmatterVisualPacket.CODEC));

    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterPhaseTuning.PresetPacket>>
            DARKMATTER_PHASE_PRESET = PACKET_TYPES.register("darkmatter_phase_preset",
            () -> new PacketType<>(DarkmatterPhaseTuning.PresetPacket.class, DarkmatterPhaseTuning.PresetPacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ServerGamePacketListenerImpl, DarkmatterRadiation.TogglePacket>>
            DARKMATTER_RADIATION_TOGGLE = PACKET_TYPES.register("darkmatter_radiation_toggle",
            () -> new PacketType<>(DarkmatterRadiation.TogglePacket.class, DarkmatterRadiation.TogglePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, DarkmatterRadiation.ExposurePacket>>
            DARKMATTER_RADIATION_EXPOSURE = PACKET_TYPES.register("darkmatter_radiation_exposure",
            () -> new PacketType<>(DarkmatterRadiation.ExposurePacket.class, DarkmatterRadiation.ExposurePacket.CODEC));
    public static final DeferredHolder<PacketType<?, ?>, PacketType<ClientPacketListener, MentaloutVisualPacket>>
            MENTALOUT_VISUAL = PACKET_TYPES.register("mentalout_visual",
            () -> new PacketType<>(MentaloutVisualPacket.class, MentaloutVisualPacket.CODEC));

    private AddonPacketTypes() {
    }
}
