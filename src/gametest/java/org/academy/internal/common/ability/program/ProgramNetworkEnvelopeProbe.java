package org.academy.internal.common.ability.program;

import net.minecraft.network.VarInt;
import io.netty.buffer.Unpooled;
import org.misaka.api.common.network.NetworkSystem;
import org.misaka.api.common.network.packet.C2SPacket;
import org.misaka.api.common.network.packet.S2CPacket;


/** Real Misaka envelope codecs with explicit fixture ownership of all temporary/body buffers. */
final class ProgramNetworkEnvelopeProbe {
    private ProgramNetworkEnvelopeProbe() {}
    record Observation(int payloadBytes, int envelopeBytes, Object packet) {}

    static Observation roundTrip(Object packet) {
        Object sent = wrap(packet);
        var buffer = Unpooled.buffer();
        try {
            if (sent instanceof S2CPacket wrapper) S2CPacket.STREAM_CODEC.encode(buffer, wrapper);
            else C2SPacket.STREAM_CODEC.encode(buffer, (C2SPacket) sent);
            int envelopeBytes = buffer.readableBytes();
            if (sent instanceof S2CPacket) S2CPacket.STREAM_CODEC.decode(buffer).write(buffer);
            else C2SPacket.STREAM_CODEC.decode(buffer).write(buffer);
            int id = VarInt.read(buffer);
            if (id != NetworkSystem.getPacketType(packet.getClass()).getPacketId())
                throw new IllegalStateException("Misaka registry id changed");
            int payloadBytes = buffer.readableBytes();
            var decoded = NetworkSystem.getPacketTypeById(id).codec().decode(buffer);
            if (buffer.isReadable()) throw new IllegalStateException("Envelope codec left bytes");
            return new Observation(payloadBytes, envelopeBytes, decoded);
        } finally {
            buffer.release();
        }
    }

    private static Object wrap(Object packet) {
        if (packet instanceof AbilityProgramManager.RequestPacket value) return new C2SPacket(value);
        if (packet instanceof AbilityProgramManager.ImportPacket value) return new C2SPacket(value);
        if (packet instanceof AbilityProgramManager.SavePacket value) return new C2SPacket(value);
        if (packet instanceof AbilityProgramManager.ExecutePacket value) return new C2SPacket(value);
        if (packet instanceof AbilityProgramManager.DismissStarterPacket value) return new C2SPacket(value);
        if (packet instanceof AbilityProgramManager.SyncPacket value) return new S2CPacket(value);
        if (packet instanceof AbilityProgramManager.ResultPacket value) return new S2CPacket(value);
        throw new IllegalArgumentException("Not a program packet");
    }
}
