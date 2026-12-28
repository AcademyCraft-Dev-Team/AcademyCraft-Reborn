package org.academy.internal.server.ability;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import org.academy.internal.common.world.level.block.entity.BlockEntityTypes;
import org.academy.internal.common.world.level.block.entity.DarkmatterBlockEntity;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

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
        if (packet instanceof ClientboundBlockEntityDataPacket update
                && update.getType() == BlockEntityTypes.DARKMATTER_BLOCK.get()
                && player.level().hasChunkAt(update.getPos())
                && player.level().getBlockEntity(update.getPos()) instanceof DarkmatterBlockEntity darkmatter) {
            return ClientboundBlockEntityDataPacket.create(darkmatter, (entity, access) -> darkmatter.updateFor(player.getUUID()));
        }
        return packet;
    }
}
