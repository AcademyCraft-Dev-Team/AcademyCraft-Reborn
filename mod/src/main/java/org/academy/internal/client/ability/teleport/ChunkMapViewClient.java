package org.academy.internal.client.ability.teleport;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapPackets;
import org.academy.internal.common.ability.teleport.chunk.ChunkLeapRegion;
import org.jspecify.annotations.Nullable;
import org.misaka.MisakaNetworkClient;

public final class ChunkMapViewClient {
    public static final int MAX_REQUEST_SIDE = 40;
    public static final int MAX_REQUEST_CHUNKS = 1600;
    private static final long REQUEST_DEBOUNCE_MS = 150L;
    private static int nextEpoch;
    private int epoch;
    private @Nullable ResourceKey<Level> lastDimension;
    private @Nullable ChunkLeapRegion lastRequested;
    private long lastRequestAt;
    private boolean viewDirty = true;

    private static ChunkLeapRegion clamp(ResourceKey<Level> dimension, ChunkLeapRegion visible) {
        var radiusSide = ChunkLeapClientConfig.viewRadiusChunks() * 2;
        var maxSide = Math.clamp(radiusSide, 1, MAX_REQUEST_SIDE);
        var width = Math.min(visible.width(), maxSide);
        var height = Math.min(visible.height(), maxSide);
        if ((long) width * height > MAX_REQUEST_CHUNKS) {
            while ((long) width * height > MAX_REQUEST_CHUNKS) {
                if (width >= height && width > 1) width--;
                else if (height > 1) height--;
                else break;
            }
        }
        return ChunkLeapRegion.ofChunks(dimension,
                visible.minChunkX() + (visible.width() - width) / 2,
                visible.minChunkZ() + (visible.height() - height) / 2,
                width, height);
    }

    public static ResourceKey<Level> playerDimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? Level.OVERWORLD : level.dimension();
    }

    public void invalidate() {
        viewDirty = true;
    }

    public int epoch() {
        return epoch;
    }

    public void newEpoch() {
        epoch = ++nextEpoch;
        lastRequested = null;
        viewDirty = true;
    }

    public void release(@Nullable ResourceKey<Level> dimension) {
        if (dimension == null) return;
        MisakaNetworkClient.send(new ChunkLeapPackets.ViewReleasePacket(dimension.identifier().toString()));
    }

    public void tick(@Nullable ResourceKey<Level> dimension, ChunkLeapRegion visible, boolean autoLoad) {
        if (dimension == null) return;
        if (lastDimension != null && !lastDimension.equals(dimension)) {
            release(lastDimension);
        }
        lastDimension = dimension;
        if (!autoLoad) return;
        var forced = viewDirty;
        if (!forced && !needsRequest(dimension, visible)) return;

        var now = System.currentTimeMillis();
        if (now - lastRequestAt < REQUEST_DEBOUNCE_MS) return;
        lastRequestAt = now;
        viewDirty = false;

        var clamped = clamp(dimension, visible);
        if (!forced && clamped.equals(lastRequested) && epoch != 0) return;
        lastRequested = clamped;
        MisakaNetworkClient.send(new ChunkLeapPackets.ViewRequestPacket(
                clamped, epoch, ChunkLeapClientConfig.active().getEntityRefreshTicks()));
    }

    private boolean needsRequest(ResourceKey<Level> dimension, ChunkLeapRegion visible) {
        if (lastRequested == null) return true;
        if (!lastRequested.dimension().equals(dimension)) return true;
        return !lastRequested.equals(clamp(dimension, visible));
    }
}
