package org.academy.internal.client.render.erosion;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.Blocks;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.common.geometry.MaterialGrid.Finish;

final class ThermalFinish {
    private ThermalFinish() {
    }

    static TextureAtlasSprite sprite(Finish finish, BlockAndTintGetter level, BlockPos pos) {
        var state = (finish == Finish.MOLTEN ? Blocks.MAGMA_BLOCK : Blocks.COAL_BLOCK).defaultBlockState();
        return Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(state)
                .particleMaterial(level, pos, state).sprite();
    }

    static int emission(Finish finish, float heat) {
        return Math.round(heat * (finish == Finish.MOLTEN ? 15 : finish == Finish.CHARRED ? 9 : 0));
    }

    static int light(Finish finish, int packed, float heat) {
        return (packed & 0xffff0000) | Math.max(packed & 0xffff, emission(finish, heat) << 4);
    }

    static int tint(Finish finish, int color, float heat) {
        if (finish == Finish.ORIGINAL) return color;
        int cold = finish == Finish.MOLTEN ? 0xff302a29 : 0xff463935;
        int ember = finish == Finish.MOLTEN ? 0xffad3615 : 0xff782c18;
        int bright = finish == Finish.MOLTEN ? 0xffffb545 : 0xffff7b25;
        int tint = heat < .5f ? ARGB.srgbLerp(heat * 2, cold, ember) : ARGB.srgbLerp(heat * 2 - 1, ember, bright);
        return ARGB.multiply(color, tint);
    }

    static CutVertex shade(CutVertex vertex, Finish finish, float heat) {
        return finish == Finish.ORIGINAL ? vertex : new CutVertex(vertex.position(), vertex.u(), vertex.v(),
                vertex.normal(), tint(finish, vertex.color(), heat), light(finish, vertex.light(), heat), vertex.overlay());
    }

    static double time() {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : level.getGameTime();
    }
}
