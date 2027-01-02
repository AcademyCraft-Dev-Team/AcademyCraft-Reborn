package org.academy.internal.client.render.erosion;

import org.academy.api.client.render.state.QuadData;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.academy.internal.common.erosion.ErodedBlocks;
import org.jspecify.annotations.Nullable;

public final class TerrainLighting {
    private final BlockAndTintGetter level;
    private final BlockPos pos;
    private final boolean eroded;
    private final int emission;
    private final VoxelLighting lighting;
    private TerrainLighting(BlockAndTintGetter level, BlockPos pos, BlockState state, boolean eroded, boolean ao) {
        this.level = level;
        this.pos = pos.immutable();
        this.eroded = eroded;
        emission = state.getLightEmission(level, pos);
        lighting = new VoxelLighting(level, ao && emission == 0);
    }

    public static @Nullable TerrainLighting prepare(BlockAndTintGetter level, BlockPos pos, BlockState state, boolean ao) {
        if (level instanceof ErosionRegion.View view) {
            if (!view.academy$erosion().near(pos)) return null;
        } else if (!(level instanceof ClientLevel || level instanceof ErodedBlocks.View)) return null;
        boolean eroded = ErosionRegion.cell(level, pos, state) != null;
        if (!eroded && (!(level instanceof ErosionRegion.View) || !state.isSolidRender(level, pos))) return null;
        return new TerrainLighting(level, pos, state, eroded, ao);
    }

    private VoxelLighting.@Nullable Sample sample(BakedQuad quad, int vertex) {
        var p = QuadData.position(quad, vertex);
        var sample = lighting.terrain(pos.getX() * 16 + Math.round(p.x() * 16),
                pos.getY() * 16 + Math.round(p.y() * 16), pos.getZ() * 16 + Math.round(p.z() * 16),
                quad.getDirection(), eroded, quad.hasAmbientOcclusion());
        if (sample == null) return null;
        float shade = level.getShade(quad.getDirection(), quad.isShade()) * sample.shade();
        int baked = quad.getVertices()[vertex * QuadData.STRIDE + 6];
        return new VoxelLighting.Sample(sample.light(), shade).emitting(Math.max(emission, (baked >> 4) & 15));
    }

    public void apply(BakedQuad quad, float[] brightness, int[] light) {
        for (int i = 0; i < 4; i++) {
            var sample = sample(quad, i);
            if (sample == null) continue;
            brightness[i] = sample.shade();
            light[i] = sample.light();
        }
    }

    public void apply(BakedQuad quad, SodiumOutput output) {
        for (int i = 0; i < 4; i++) {
            var sample = sample(quad, i);
            if (sample != null) output.academy$light(i, sample.light(), sample.shade());
        }
    }

    public interface SodiumOutput {
        void academy$light(int vertex, int light, float brightness);
    }
}
