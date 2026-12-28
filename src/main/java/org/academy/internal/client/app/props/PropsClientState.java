package org.academy.internal.client.app.props;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.academy.api.common.attribute.AbilityFactor;
import org.academy.internal.common.attribute.PropsMath;
import org.academy.internal.common.attribute.PropsPackets;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;
import org.misaka.api.common.network.annotation.SubscribePacket;

import java.util.Arrays;

public final class PropsClientState {
    private static final double[] VALUES = new double[AbilityFactor.values().length];
    private static int lockedMask;
    private static boolean started;
    private static @Nullable ClientPacketListener connection;
    private static int connectedTicks;
    private static long lastRequestNanos;

    private PropsClientState() {
    }

    public static void init() {
        MisakaNetworkClient.NETWORK_MANAGER.register(PropsClientState.class);
        NeoForge.EVENT_BUS.register(PropsClientState.class);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post ignored) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.getConnection() == null) return;
        if (connection != client.getConnection()) {
            connection = client.getConnection();
            connectedTicks = 0;
            lastRequestNanos = 0L;
        }
        if (connectedTicks < 20 && ++connectedTicks == 20) requestSync();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut ignored) {
        connection = null;
        connectedTicks = 0;
        lastRequestNanos = 0L;
        Arrays.fill(VALUES, 0.0);
        lockedMask = 0;
        started = false;
    }

    public static void requestSync() {
        var client = Minecraft.getInstance();
        if (client.player == null || client.getConnection() == null) return;
        long now = System.nanoTime();
        if (lastRequestNanos != 0L && now - lastRequestNanos < 2_000_000_000L) return;
        lastRequestNanos = now;
        MisakaNetworkClient.send(new PropsPackets.RequestSyncPacket(
                new PropsPackets.SyncPacket(VALUES, lockedMask, started)));
    }

    @SubscribePacket
    public static void sync(PropsPackets.SyncPacket packet) {
        var incoming = packet.values();
        System.arraycopy(incoming, 0, VALUES, 0, Math.min(incoming.length, VALUES.length));
        lockedMask = packet.lockedMask();
        started = packet.started();
    }

    public static double get(AbilityFactor factor) {
        return VALUES[factor.ordinal()];
    }

    public static double total() {
        return Arrays.stream(VALUES).sum();
    }

    public static double coefficient() {
        return PropsMath.acquisitionCoefficient(total());
    }

    public static boolean isLocked(AbilityFactor factor) {
        return (lockedMask & factor.bit()) != 0;
    }

    static void setLockedLocally(AbilityFactor factor, boolean locked) {
        if (locked) {
            lockedMask |= factor.bit();
        } else {
            lockedMask &= ~factor.bit();
        }
    }

    public static boolean isStarted() {
        return started;
    }
}
