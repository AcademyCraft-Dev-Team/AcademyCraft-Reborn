package org.academy.api.client.render.state;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;

public final class LightCoordsUtil {
    public static final int FULL_BRIGHT = LightTexture.FULL_BRIGHT;

    public static int getLightCoords(BlockAndTintGetter level, BlockPos pos) {
        return LevelRenderer.getLightColor(level, pos);
    }

    public static int lightCoordsWithEmission(int light, int emission) {
        return LightTexture.pack(Math.max(LightTexture.block(light), emission), Math.max(LightTexture.sky(light), emission));
    }

    public static int max(int first, int second) {
        return LightTexture.pack(Math.max(LightTexture.block(first), LightTexture.block(second)),
                Math.max(LightTexture.sky(first), LightTexture.sky(second)));
    }

    public static int smoothPack(int block, int sky) {
        return block & 255 | (sky & 255) << 16;
    }

    public static int smoothBlock(int light) {
        return light & 255;
    }

    public static int smoothSky(int light) {
        return light >>> 16 & 255;
    }

    private LightCoordsUtil() {}
}
