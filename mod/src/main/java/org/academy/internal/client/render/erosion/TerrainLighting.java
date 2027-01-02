package org.academy.internal.client.render.erosion;

import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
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
        if (!eroded && (!(level instanceof ErosionRegion.View) || !state.isSolidRender())) return null;
        return new TerrainLighting(level, pos, state, eroded, ao);
    }

    private VoxelLighting.@Nullable Sample sample(BakedQuad quad, int vertex) {
        var p = quad.position(vertex);
        var info = quad.materialInfo();
        var sample = lighting.terrain(pos.getX() * 16 + Math.round(p.x() * 16),
                pos.getY() * 16 + Math.round(p.y() * 16), pos.getZ() * 16 + Math.round(p.z() * 16),
                quad.direction(), eroded, info.ambientOcclusion());
        if (sample == null) return null;
        var direction = info.shadeDirectionOverride() == null ? quad.direction() : info.shadeDirectionOverride();
        float shade = level.cardinalLighting().byFace(direction) * sample.shade();
        return new VoxelLighting.Sample(sample.light(), shade).emitting(Math.max(emission, info.lightEmission()));
    }

    public void apply(BakedQuad quad, QuadInstance output) {
        for (int i = 0; i < 4; i++) {
            var sample = sample(quad, i);
            if (sample == null) continue;
            output.setBrightness(i, (short) ARGB.as8BitChannel(sample.shade()));
            output.setLightCoords(i, sample.light());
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
