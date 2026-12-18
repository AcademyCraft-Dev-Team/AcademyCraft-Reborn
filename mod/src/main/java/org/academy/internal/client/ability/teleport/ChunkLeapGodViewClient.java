package org.academy.internal.client.ability.teleport;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ChunkPos;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;

public final class ChunkLeapGodViewClient {
    private static volatile boolean ready;

    private ChunkLeapGodViewClient() {
    }

    public static void onStatus(ChunkLeapPackets.GodViewStatusPacket packet) {
        if (!packet.active()) {
            ready = false;
            ChunkLeapGodView.leave();
            return;
        }
        if (!packet.sameDimension()) {
            ready = false;
            ChunkLeapGodView.leave();
            return;
        }
        ready = true;
        if (ChunkLeapGodView.isActive()) {
            ChunkLeapGodView.refocus(packet.blockX() + 0.5, packet.blockZ() + 0.5);
        } else {
            ChunkLeapGodView.enter(packet.blockX() + 0.5, packet.blockY(), packet.blockZ() + 0.5);
        }
    }

    public static boolean isReady() {
        return ready && ChunkLeapGodView.isActive();
    }

    public static void reset() {
        ready = false;
        ChunkLeapGodView.leave();
    }

    public static ChunkPos localChunk() {
        var player = Minecraft.getInstance().player;
        return player == null ? new ChunkPos(0, 0) : player.chunkPosition();
    }
}
