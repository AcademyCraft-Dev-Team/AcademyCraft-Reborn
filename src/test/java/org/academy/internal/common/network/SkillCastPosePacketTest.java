package org.academy.internal.common.network;

import org.misaka.api.common.network.packet.Clientbound;
import io.netty.buffer.Unpooled;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import org.academy.api.common.ability.SkillCastPoseId;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class SkillCastPosePacketTest {
    private static final Identifier DIMENSION = Identifier.withDefaultNamespace("the_nether");

    @Test
    void roundTripsEveryPoseAndFlagCombination() {
        assertEquals(1, SkillCastPosePacket.FLAG_ACTIVE);
        assertEquals(2, SkillCastPosePacket.FLAG_LOOPING);
        assertEquals(4, SkillCastPosePacket.FLAG_MIRROR_HAND);
        assertEquals(8, SkillCastPosePacket.FLAG_CHARGING);
        // Inactive clear packet (NONE + flags 0)
        assertRoundTrip(SkillCastPoseId.NONE, (byte) 0, 0, 0.0f);
        byte[] validActiveFlags = {
                SkillCastPosePacket.FLAG_ACTIVE,
                (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_MIRROR_HAND),
                (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING),
                (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING | SkillCastPosePacket.FLAG_MIRROR_HAND),
                (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING | SkillCastPosePacket.FLAG_CHARGING),
                (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING | SkillCastPosePacket.FLAG_MIRROR_HAND | SkillCastPosePacket.FLAG_CHARGING)
        };
        for (var pose : SkillCastPoseId.values()) {
            if (pose == SkillCastPoseId.NONE) continue;
            for (byte flags : validActiveFlags) {
                boolean charging = (flags & SkillCastPosePacket.FLAG_CHARGING) != 0;
                float[] progresses = charging ? new float[]{0, 0.127f, 0.5f, 0.91f, 1} : new float[]{0};
                for (int duration : new int[]{0, SkillCastPosePacket.MAX_DURATION_TICKS}) {
                    for (float progress : progresses) {
                        assertRoundTrip(pose, flags, duration, progress);
                    }
                }
            }
        }
    }

    private static void assertRoundTrip(SkillCastPoseId pose, byte flags, int duration, float progress) {
        var original = new SkillCastPosePacket(DIMENSION, 300, pose, flags, duration, -0.625f, progress);
        var buffer = Unpooled.buffer();
        try {
            SkillCastPosePacket.CODEC.encode(buffer, original);
            assertEquals(Math.round(progress * 255.0f), buffer.getUnsignedByte(buffer.writerIndex() - 1));
            var decoded = SkillCastPosePacket.CODEC.decode(buffer);
            assertEquals(DIMENSION, decoded.dimension);
            assertEquals(original.actorEntityId, decoded.actorEntityId);
            assertEquals(pose, decoded.pose);
            assertEquals(flags, decoded.flags);
            assertEquals(duration, decoded.durationTicks);
            assertEquals(original.rollRadians, decoded.rollRadians);
            assertEquals(progress, decoded.chargeProgress, 1.0f / 255.0f);
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsMalformedWireValues() {
        assertRejected(-1, 0, 0, 0, 0);
        assertRejected(0, 34, 0, 0, 0);
        assertRejected(0, 255, 0, 0, 0);
        assertRejected(0, 0, 0, -1, 0);
        assertRejected(0, 0, 0, 201, 0);
        for (int flags : new int[]{0x10, 0x80, 0xFF}) {
            assertRejected(0, 0, flags, 0, 0);
            assertThrows(IllegalArgumentException.class,
                    () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.NONE, (byte) flags, 0, 0));
        }
        for (float roll : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertRejected(0, 0, 0, 0, roll);
        }
        // Contradictory semantic combinations must be rejected.
        assertThrows(IllegalArgumentException.class,
                () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.NONE, SkillCastPosePacket.FLAG_ACTIVE, 10, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.ELECTRO_COIN_CHARGE,
                        (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_CHARGING), 30, 0, 0.5f));
        assertThrows(IllegalArgumentException.class,
                () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.ELECTRO_ARC_SNAP,
                        SkillCastPosePacket.FLAG_ACTIVE, 10, 0, 0.5f));
        assertThrows(IllegalArgumentException.class,
                () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.ELECTRO_ARC_SNAP, (byte) 0, 10, 0, 0));
    }

    @Test
    void quantizesTheFullUnsignedByteRangeAndDefaultsLegacyConstructorToZero() {
        var legacy = new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.NONE, (byte) 0, 0, 0);
        assertEquals(0.0f, legacy.chargeProgress);
        for (int value = 0; value <= 255; value++) {
            float progress = SkillCastPosePacket.decodeChargeByte(value);
            assertEquals(value / 255.0f, progress);
            assertEquals(value, SkillCastPosePacket.encodeChargeByte(progress));
        }
    }

    @Test
    void rejectsInvalidChargeProgressBeforeEncoding() {
        byte chargeFlags = (byte) (SkillCastPosePacket.FLAG_ACTIVE | SkillCastPosePacket.FLAG_LOOPING | SkillCastPosePacket.FLAG_CHARGING);
        for (float progress : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                -0.001f, Math.nextUp(1.0f)}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new SkillCastPosePacket(DIMENSION, 0, SkillCastPoseId.ELECTRO_COIN_CHARGE, chargeFlags, 30, 0, progress));
        }
    }

    @Test
    void retainsWireOrderAndClipMetadata() {
        var names = new String[]{
                "none", "mental_remote_click", "mental_temple_focus", "vector_palm_snap",
                "vector_ground_stomp", "vector_charge_brace", "darkmatter_matter_weave", "darkmatter_slash_sweep",
                "electro_coin_charge", "electro_railgun_fire", "electro_arc_snap", "electro_spear_thrust",
                "electro_nova_burst", "electro_sky_call", "electro_magnet_channel", "electro_bio_overdrive",
                "teleport_finger_lock", "teleport_snap_blink", "teleport_dart_flick", "teleport_spatial_slice",
                "teleport_coop_link", "melt_palm_beam", "melt_cannon_charge", "melt_shield_wall",
                "melt_jet_dash", "melt_zero_point_cut", "vector_abyss_sever", "vector_wing_surge",
                "aero_breeze_flick", "aero_palm_push", "aero_vortex_weave", "aero_dome_hold",
                "mental_queen_shatter", "darkmatter_wings_spread"
        };
        var poses = SkillCastPoseId.values();
        var uniqueNames = new HashSet<String>();
        assertEquals(names.length, poses.length);
        for (int ordinal = 0; ordinal < names.length; ordinal++) {
            var pose = SkillCastPoseId.fromOrdinal(ordinal);
            assertSame(poses[ordinal], pose);
            assertEquals(ordinal, pose.ordinal());
            assertEquals(names[ordinal], pose.clipName());
            assertFalse(pose.clipName().isBlank());
            assertTrue(uniqueNames.add(pose.clipName()));
            assertTrue(pose.cameraImpulseStrength() >= 0.0f && pose.cameraImpulseStrength() <= 1.0f);
            assertEquals(switch (ordinal) {
                case 2, 5, 6, 8, 14, 16, 22, 23, 30 -> true;
                default -> false;
            }, pose.defaultLooping());
        }
        assertSame(SkillCastPoseId.NONE, SkillCastPoseId.fromOrdinal(-1));
        assertSame(SkillCastPoseId.NONE, SkillCastPoseId.fromOrdinal(names.length));
    }

    @Test
    void retainsClientRegistration() throws IOException {
        assertTrue(Clientbound.class.isAssignableFrom(SkillCastPosePacket.class));

        var packetTypes = new ClassNode();
        try (var bytecode = PacketTypes.class.getResourceAsStream("PacketTypes.class")) {
            assertNotNull(bytecode);
            new ClassReader(bytecode).accept(packetTypes, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        var initializer = packetTypes.methods.stream().filter(method -> method.name.equals("<clinit>"))
                .findFirst().orElseThrow();
        for (var instruction : initializer.instructions) {
            if (instruction instanceof LdcInsnNode id && "skill_cast_pose".equals(id.cst)
                    && id.getPrevious() instanceof FieldInsnNode registry && registry.getOpcode() == Opcodes.GETSTATIC
                    && registry.name.equals("PACKET_TYPES")
                    && id.getNext() instanceof LdcInsnNode type
                    && org.objectweb.asm.Type.getType(SkillCastPosePacket.class).equals(type.cst)
                    && type.getNext() instanceof InvokeDynamicInsnNode factory
                    && factory.getNext() instanceof MethodInsnNode register && register.name.equals("clientbound")
                    && register.getNext() instanceof FieldInsnNode holder && holder.getOpcode() == Opcodes.PUTSTATIC
                    && holder.name.equals("SKILL_CAST_POSE")) return;
        }
        fail("Missing skill_cast_pose clientbound registration");
    }

    private static void assertRejected(int entityId, int poseOrdinal, int flags, int duration, float roll) {
        var buffer = Unpooled.buffer();
        try {
            Identifier.STREAM_CODEC.encode(buffer, DIMENSION);
            ByteBufCodecs.VAR_INT.encode(buffer, entityId);
            buffer.writeByte(poseOrdinal);
            buffer.writeByte(flags);
            ByteBufCodecs.VAR_INT.encode(buffer, duration);
            buffer.writeFloat(roll);
            buffer.writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> SkillCastPosePacket.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
