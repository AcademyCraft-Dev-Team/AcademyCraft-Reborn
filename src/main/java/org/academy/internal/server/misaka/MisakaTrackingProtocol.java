package org.academy.internal.server.misaka;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.academy.internal.common.network.misaka.MisakaTrackingPacket;
import org.academy.internal.common.world.entity.misaka.protection.MisakaLifecycleGuard;
import org.academy.internal.common.world.entity.misaka.MisakaSisterEntity;
import org.misaka.api.common.network.packet.S2CPacket;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.lang.invoke.MethodType;

/** Issues statements only from the native pairing operation on the server thread. */
public final class MisakaTrackingProtocol {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Map<ServerGamePacketListenerImpl, Session> SESSIONS = new WeakHashMap<>();

    private MisakaTrackingProtocol() {
    }

    public static void clearServer(MinecraftServer server) {
        boolean owner = WALKER.walk(frames -> frames.filter(frame -> frame.getDeclaringClass() != MisakaTrackingProtocol.class)
                .findFirst().map(frame -> frame.getDeclaringClass() == MisakaLifecycleGuard.class
                        && frame.getMethodName().equals("serverStopped")).orElse(false));
        if (!owner) return;
        SESSIONS.entrySet().removeIf(entry -> entry.getKey().player.level().getServer() == server);
    }

    public static Packet<?> start(ServerEntity sender, Entity entity, ServerPlayer player, Packet<?> vanilla) {
        if (!(entity instanceof MisakaSisterEntity)) return vanilla;
        if (!nativePairing(player, "academy$announcePairing") || !MisakaLifecycleGuard.mayStartTracking(sender, entity, player)) {
            throw new SecurityException("Untrusted Misaka tracking start");
        }
        Session session = SESSIONS.computeIfAbsent(player.connection, ignored -> new Session());
        long generation = ++session.generation;
        session.leases.put(entity.getId(), new Lease(entity, generation));
        return bundle(new MisakaTrackingPacket(true, session.id, entity.level().dimension().identifier(),
                entity.getUUID(), entity.getId(), generation, ++session.sequence), vanilla);
    }

    public static Packet<?> stop(ServerEntity sender, Entity entity, ServerPlayer player, Packet<?> vanilla) {
        if (!(entity instanceof MisakaSisterEntity)) return vanilla;
        if (!nativePairing(player, "academy$authorizeUnpairing") || !MisakaLifecycleGuard.mayStopTracking(sender, entity, player)) {
            throw new SecurityException("Untrusted Misaka tracking stop");
        }
        Session session = SESSIONS.get(player.connection);
        Lease lease = session == null ? null : session.leases.get(entity.getId());
        if (lease == null || lease.entity != entity) return vanilla;
        session.leases.remove(entity.getId());
        return bundle(new MisakaTrackingPacket(false, session.id, entity.level().dimension().identifier(),
                entity.getUUID(), entity.getId(), lease.generation, ++session.sequence), vanilla);
    }

    private static boolean nativePairing(ServerPlayer player, String method) {
        if (!player.level().getServer().isSameThread()) return false;
        return WALKER.walk(frames -> frames.filter(frame -> frame.getDeclaringClass() != MisakaTrackingProtocol.class)
                .findFirst().map(frame -> {
                    if (frame.getDeclaringClass() != ServerEntity.class || !frame.getMethodName().endsWith(method)) return false;
                    for (var candidate : ServerEntity.class.getDeclaredMethods()) {
                        if (!candidate.getName().equals(frame.getMethodName()) || !MethodType.methodType(candidate.getReturnType(),
                                candidate.getParameterTypes()).descriptorString().equals(frame.getDescriptor())) continue;
                        MixinMerged origin = candidate.getDeclaredAnnotation(MixinMerged.class);
                        return origin != null && origin.mixin().equals("org.academy.mixin.common.MixinMisakaServerPairing");
                    }
                    return false;
                }).orElse(false));
    }

    private static ClientboundBundlePacket bundle(MisakaTrackingPacket statement, Packet<?> vanilla) {
        ArrayList<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        // Misaka's generic listener is narrower than the vanilla game-listener interface.
        packets.add(asGamePacket(new S2CPacket(statement)));
        if (vanilla instanceof ClientboundBundlePacket bundle) {
            bundle.subPackets().forEach(packets::add);
        } else {
            packets.add(asGamePacket(vanilla));
        }
        return new ClientboundBundlePacket(packets);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Packet<? super ClientGamePacketListener> asGamePacket(Packet<?> packet) {
        return (Packet) packet;
    }

    private static final class Session {
        private final UUID id = UUID.randomUUID();
        private long sequence;
        private long generation;
        private final Map<Integer, Lease> leases = new HashMap<>();
    }

    private record Lease(Entity entity, long generation) {
    }
}
