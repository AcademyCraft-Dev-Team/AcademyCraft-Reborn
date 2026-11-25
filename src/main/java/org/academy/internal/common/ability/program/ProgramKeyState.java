package org.academy.internal.common.ability.program;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.academy.internal.common.network.PacketTypes;
import org.misaka.api.common.network.ThreadType;
import org.misaka.api.common.network.annotation.PacketTarget;
import org.misaka.api.common.network.packet.Packet;
import org.misaka.api.common.network.packet.PacketType;

import java.util.BitSet;
import java.util.Locale;
import java.util.WeakHashMap;

/** A short-lived in-game keyboard snapshot, scoped to an active program user's connection. */
public final class ProgramKeyState {
    public static final int LAST_KEY = 348;
    public static final int SNAPSHOT_BYTES = (LAST_KEY + 8) / 8;
    private static final long EXPIRY_TICKS = 50;
    private static final WeakHashMap<ServerPlayer, Snapshot> STATES = new WeakHashMap<>();

    private ProgramKeyState() {}

    static void accept(ServerPlayer player, byte[] keys) {
        var tick = player.level().getGameTime();
        var old = STATES.get(player);
        if (old != null && old.tick() == tick) return;
        STATES.put(player, new Snapshot(BitSet.valueOf(keys), tick));
    }

    public static boolean down(ServerPlayer player, String requested) {
        var snapshot = STATES.get(player);
        if (snapshot == null) return false;
        var elapsed = player.level().getGameTime() - snapshot.tick();
        if (elapsed < 0 || elapsed > EXPIRY_TICKS) return false;
        var text = requested.strip().toLowerCase(Locale.ROOT);
        if (text.startsWith("key.keyboard.")) text = text.substring("key.keyboard.".length());
        return switch (text) {
            case "shift" -> snapshot.keys().get(340) || snapshot.keys().get(344);
            case "ctrl", "control" -> snapshot.keys().get(341) || snapshot.keys().get(345);
            case "alt" -> snapshot.keys().get(342) || snapshot.keys().get(346);
            default -> {
                var key = keyCode(text);
                yield key >= 0 && snapshot.keys().get(key);
            }
        };
    }

    private static int keyCode(String text) {
        if (text.length() == 1) {
            var character = text.charAt(0);
            if (character >= 'a' && character <= 'z') return Character.toUpperCase(character);
            if (character >= '0' && character <= '9' || "'-=[]\\;`,./".indexOf(character) >= 0) return character;
        }
        if (text.startsWith("f") && text.length() <= 3) {
            try {
                var key = Integer.parseInt(text.substring(1));
                if (key >= 1 && key <= 25) return 289 + key;
            } catch (NumberFormatException ignored) {
            }
        }
        return switch (text) {
            case "space" -> 32;
            case "escape", "esc" -> 256;
            case "enter" -> 257;
            case "tab" -> 258;
            case "backspace" -> 259;
            case "insert" -> 260;
            case "delete" -> 261;
            case "right", "\u2192" -> 262;
            case "left", "\u2190" -> 263;
            case "down", "\u2193" -> 264;
            case "up", "\u2191" -> 265;
            case "page.up", "pageup" -> 266;
            case "page.down", "pagedown" -> 267;
            case "home" -> 268;
            case "end" -> 269;
            case "caps.lock", "capslock" -> 280;
            case "scroll.lock", "scrolllock" -> 281;
            case "num.lock", "numlock" -> 282;
            case "print.screen", "printscreen" -> 283;
            case "pause" -> 284;
            case "left.shift" -> 340;
            case "left.control" -> 341;
            case "left.alt" -> 342;
            case "right.shift" -> 344;
            case "right.control" -> 345;
            case "right.alt" -> 346;
            default -> -1;
        };
    }

    @PacketTarget(ThreadType.SERVER)
    public static final class InputPacket extends Packet<ServerGamePacketListenerImpl, InputPacket> {
        public static final StreamCodec<ByteBuf, InputPacket> CODEC = ByteBufCodecs.byteArray(SNAPSHOT_BYTES)
                .map(InputPacket::new, packet -> packet.keys);
        private final byte[] keys;

        public InputPacket(byte[] keys) {
            if (keys.length > SNAPSHOT_BYTES) throw new IllegalArgumentException("Oversized program input snapshot");
            this.keys = keys.clone();
        }

        byte[] keys() {
            return keys;
        }

        @Override
        public PacketType<ServerGamePacketListenerImpl, InputPacket> getPacketType() {
            return PacketTypes.ABILITY_PROGRAM_KEYS.get();
        }
    }

    private record Snapshot(BitSet keys, long tick) {}
}
