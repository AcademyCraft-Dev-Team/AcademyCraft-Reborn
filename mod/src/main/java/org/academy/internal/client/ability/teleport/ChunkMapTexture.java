package org.academy.internal.client.ability.teleport;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.util.FastColor;
import org.academy.AcademyCraft;
import org.academy.internal.common.ability.teleport.map.MapTileBuilder;
import org.jspecify.annotations.Nullable;

public final class ChunkMapTexture {
    public static final int SIZE = 2048;
    public static final int WINDOW_CHUNKS = SIZE / MapTileBuilder.DETAIL;
    private static final long UPLOAD_INTERVAL_MS = 200L;

    private static final ResourceLocation TEXTURE_ID = AcademyCraft.academy("chunk_leap/map");

    private final NativeImage image;
    private @Nullable DynamicTexture texture;
    private int originChunkX;
    private int originChunkZ;
    private boolean dirty;
    private long lastUploadMs;

    public ChunkMapTexture(int originChunkX, int originChunkZ) {
        this.originChunkX = originChunkX;
        this.originChunkZ = originChunkZ;
        this.image = new NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, true);
        this.texture = new DynamicTexture(image);
        Minecraft.getInstance().getTextureManager().register(TEXTURE_ID, texture);
    }

    public int originChunkX() {
        return originChunkX;
    }

    public int originChunkZ() {
        return originChunkZ;
    }

    public void setTexel(int chunkX, int chunkZ, int subX, int subZ, int argb) {
        var x = (chunkX - originChunkX) * MapTileBuilder.DETAIL + subX;
        var z = (chunkZ - originChunkZ) * MapTileBuilder.DETAIL + subZ;
        if (x < 0 || z < 0 || x >= SIZE || z >= SIZE) return;
        image.setPixelRGBA(x, z, FastColor.ABGR32.fromArgb32(argb));
        dirty = true;
    }

    public void setChunk(int chunkX, int chunkZ, int[] texels) {
        if (texels == null || texels.length < MapTileBuilder.texelCount()) return;
        var detail = MapTileBuilder.DETAIL;
        var baseX = (chunkX - originChunkX) * detail;
        var baseZ = (chunkZ - originChunkZ) * detail;
        if (baseX + detail <= 0 || baseZ + detail <= 0 || baseX >= SIZE || baseZ >= SIZE) return;
        for (var subZ = 0; subZ < detail; subZ++) {
            var z = baseZ + subZ;
            if (z < 0 || z >= SIZE) continue;
            var rowStart = subZ * detail;
            for (var subX = 0; subX < detail; subX++) {
                var x = baseX + subX;
                if (x < 0 || x >= SIZE) continue;
                image.setPixelRGBA(x, z, FastColor.ABGR32.fromArgb32(texels[rowStart + subX]));
            }
        }
        dirty = true;
    }

    public boolean coversWithMargin(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int margin) {
        return minChunkX - margin >= originChunkX && minChunkZ - margin >= originChunkZ
                && maxChunkX + margin < originChunkX + WINDOW_CHUNKS
                && maxChunkZ + margin < originChunkZ + WINDOW_CHUNKS;
    }

    public void reanchor(int minChunkX, int minChunkZ) {
        originChunkX = minChunkX;
        originChunkZ = minChunkZ;
        image.fillRect(0, 0, SIZE, SIZE, 0);
        dirty = true;
        lastUploadMs = 0;
        upload(true);
    }

    public void upload() {
        upload(false);
    }

    private void upload(boolean force) {
        if (!dirty && !force) return;
        var now = Util.getMillis();
        if (!force && now - lastUploadMs < UPLOAD_INTERVAL_MS) return;
        dirty = false;
        lastUploadMs = now;
        if (texture != null) texture.upload();
    }

    public ResourceLocation textureId() {
        return TEXTURE_ID;
    }

    public void close() {
        if (texture != null) {
            Minecraft.getInstance().getTextureManager().release(TEXTURE_ID);
            texture = null;
        }
    }
}
