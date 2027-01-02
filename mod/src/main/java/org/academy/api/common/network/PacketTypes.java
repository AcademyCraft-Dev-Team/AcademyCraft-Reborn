package org.academy.api.common.network;

import org.academy.AcademyCraft;
import org.academy.api.common.ability.*;
import org.academy.api.common.ability.packet.SyncAbilityCategoryPacket;
import org.academy.api.common.ability.packet.SyncAbilityDataPacket;
import org.academy.api.common.ability.packet.SyncSkillDataPacket;
import org.academy.api.common.sync.packet.SyncDataPacket;
import org.academy.api.common.vanilla.OpenScreenPacket;
import org.academy.api.common.wireless.*;
import org.academy.api.server.ability.SkillTuning;
import org.misaka.api.common.network.packet.PacketRegistry;
import org.misaka.api.common.network.packet.PacketType;
import org.misaka.api.common.network.packet.ServerboundRpc;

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

    private PacketTypes() {
    }
}
