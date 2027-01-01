package org.academy.addon;

import net.minecraft.network.protocol.PacketFlow;
import org.junit.jupiter.api.Test;
import org.misaka.api.common.network.packet.PacketType;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.academy.addon.registry.AddonPacketTypes.*;
import static org.junit.jupiter.api.Assertions.*;

class AddonPacketTypesTest {
    @Test
    void packetClassesHaveUniqueRoutesAndResolvableCodecs() {
        var serverbound = List.<PacketType<?>>of(
                PAIN_SUPPRESSION_TOGGLE, DARKMATTER_SHAPING_CAST, DARKMATTER_GENERATION_CONTROL,
                DARKMATTER_PHASE_TUNING_CONTROL, DARKMATTER_DISASSEMBLE_CAST, DARKMATTER_CUT_CAST,
                DARKMATTER_RADIATION_START, DARKMATTER_RADIATION_STOP, DARKMATTER_REPAIR_TOGGLE,
                DARKMATTER_CREATION_CAST, DARKMATTER_CREATION_EDITOR_REQUEST, DARKMATTER_CREATION_SAVE,
                DARKMATTER_CREATION_SUMMON, DARKMATTER_CREATION_DISMANTLE, DARKMATTER_SIX_WINGS_TOGGLE,
                TARGET_MISIDENTIFICATION_USE, MENTAL_INTERVENTION_USE, MENTAL_STUPOR_USE, MIND_DESTRUCTION_USE,
                MENTAL_RESISTANCE_INPUT, IMPRESSION_MANIPULATION_USE, COMMAND_POSITIONING_USE,
                MENTAL_INTRUSION_TOGGLE, SENSORY_DISTORTION_TOGGLE, MENTAL_INTRUSION_READY,
                MENTAL_INTRUSION_CLIENT_STOP, MENTAL_TAKEOVER_TOGGLE, MENTAL_TAKEOVER_READY,
                MENTAL_TAKEOVER_INTENT, MENTAL_TAKEOVER_INVENTORY_ACTION, MENTAL_TAKEOVER_STRUGGLE,
                MENTAL_TAKEOVER_APPLIED, MENTAL_TAKEOVER_STOP, PRECISION_OPERATION_REQUEST,
                PRECISION_OPERATION_SAVE, PRECISION_OPERATION_EXECUTE, MENTALOUT_ROSTER_RESYNC,
                WIDE_AREA_INTERFERENCE_ENROLL, WIDE_AREA_INTERFERENCE_COMMAND, DARKMATTER_PHASE_PRESET,
                DARKMATTER_RADIATION_TOGGLE
        );
        var clientbound = List.<PacketType<?>>of(
                DARKMATTER_SHAPING_RESULT, SYNC_DARKMATTER_STATE, DARKMATTER_CREATION_EDITOR_SNAPSHOT,
                DARKMATTER_CREATION_ROSTER_DELTA, DARKMATTER_CREATION_SUMMON_RESULT, MENTAL_RESISTANCE_STATE,
                MENTAL_INTRUSION_BEGIN, MENTAL_INTRUSION_END, MENTAL_PERCEPTION_UPDATE, MENTAL_TAKEOVER_BEGIN,
                MENTAL_TAKEOVER_FRAME, MENTAL_TAKEOVER_STATUS, MENTAL_TAKEOVER_TARGET_VIEW, MENTAL_TAKEOVER_END,
                PRECISION_OPERATION_SYNC, PRECISION_OPERATION_RESULT, MENTALOUT_ROSTER_FULL_START,
                MENTALOUT_ROSTER_FULL_CHUNK, MENTALOUT_ROSTER_DELTA, MENTALOUT_ROSTER_CLEAR,
                WIDE_AREA_INTERFERENCE_FEEDBACK, DARKMATTER_VISUAL, DARKMATTER_RADIATION_EXPOSURE, MENTALOUT_VISUAL
        );
        var classes = new HashSet<Class<?>>();
        checkRoutes(serverbound, PacketFlow.SERVERBOUND, classes);
        checkRoutes(clientbound, PacketFlow.CLIENTBOUND, classes);
    }

    private static void checkRoutes(List<PacketType<?>> types, PacketFlow flow, Set<Class<?>> classes) {
        for (var type : types) {
            var name = type.packetClass().getName();
            assertTrue(type.accepts(flow), name);
            assertFalse(type.accepts(flow.getOpposite()), name);
            assertTrue(classes.add(type.packetClass()), name);
            assertNotNull(type.codec(), name);
        }
    }
}
