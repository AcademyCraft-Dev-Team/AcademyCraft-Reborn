package org.academy.internal.server.ability;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ServerPlayer;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.academy.api.server.ability.WorldBlockTargets.hasChunkAt;

/** Supplies recipient-specific block entity data for both initial chunks and later updates. */
public final class DarkmatterBlockViews {
    private static final ThreadLocal<@Nullable UUID> OBSERVER = new ThreadLocal<>();

    private DarkmatterBlockViews() {
    }

    public static @Nullable UUID observer() {
        return OBSERVER.get();
    }

    public static void sendChunk(ServerPlayer player, Runnable send) {
        var previous = OBSERVER.get();
        OBSERVER.set(player.getUUID());
        try {
            send.run();
        } finally {
            if (previous == null) OBSERVER.remove();
            else OBSERVER.set(previous);
        }
    }

    public static Packet<?> forObserver(ServerPlayer player, Packet<?> packet) {
        if (packet instanceof ClientboundBlockEntityDataPacket update) return forObserver(player, update);
        if (packet instanceof ClientboundLevelChunkWithLightPacket chunk && observer() == null) {
            var packets = new ArrayList<Packet<? super ClientGamePacketListener>>();
            packets.add(chunk);
            appendUpdates(player, chunk, packets);
            return packets.size() == 1 ? packet : new ClientboundBundlePacket(packets);
        }
        if (packet instanceof ClientboundBundlePacket bundle) {
            var packets = new ArrayList<Packet<? super ClientGamePacketListener>>();
            boolean changed = false;
            for (var part : bundle.subPackets()) {
                Packet<? super ClientGamePacketListener> visible =
                        part instanceof ClientboundBlockEntityDataPacket update ? forObserver(player, update) : part;
                packets.add(visible);
                changed |= visible != part;
                if (part instanceof ClientboundLevelChunkWithLightPacket chunk) {
                    int size = packets.size();
                    appendUpdates(player, chunk, packets);
                    changed |= packets.size() != size;
                }
            }
            if (changed) return new ClientboundBundlePacket(packets);
        }
        return packet;
    }

    private static ClientboundBlockEntityDataPacket forObserver(ServerPlayer player, ClientboundBlockEntityDataPacket update) {
        if (update.getType() == BlockEntityTypes.DARKMATTER_BLOCK.get()
                && hasChunkAt(player.level(), update.getPos())
                && player.level().getBlockEntity(update.getPos()) instanceof DarkmatterBlockEntity darkmatter) {
            return ClientboundBlockEntityDataPacket.create(darkmatter, (entity, access) -> darkmatter.updateFor(player.getUUID()));
        }
        return update;
    }

    private static void appendUpdates(ServerPlayer player, ClientboundLevelChunkWithLightPacket chunk,
                                      List<Packet<? super ClientGamePacketListener>> packets) {
        chunk.getChunkData().getBlockEntitiesTagsConsumer(chunk.getX(), chunk.getZ()).accept((position, type, tag) -> {
            if (type != BlockEntityTypes.DARKMATTER_BLOCK.get() || !hasChunkAt(player.level(), position)
                    || !(player.level().getBlockEntity(position) instanceof DarkmatterBlockEntity block)) return;
            var visible = block.updateFor(player.getUUID());
            if (!visible.equals(tag)) {
                packets.add(ClientboundBlockEntityDataPacket.create(block, (entity, access) -> visible));
            }
        });
    }
}
