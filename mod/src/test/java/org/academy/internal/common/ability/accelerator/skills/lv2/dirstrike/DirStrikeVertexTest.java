package org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike.Client.DirStrikeGroundEffect;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DirStrikeVertexTest {
    @Test
    void shadedTintAndSmoothLightSurviveVertexPacking() {
        var instance = new QuadInstance();
        instance.setColor(0xff80c040);
        instance.setBrightness(0, (short) 204);
        instance.setLightCoords(LightCoordsUtil.smoothPack(36, 240));
        var vertex = new DirStrikeGroundEffect.CachedVertex(1, 2, 3,
                ARGB.scaleRGB(ARGB.multiply(instance.getColor(), -1), instance.getBrightness(0)), 0.5f, 0.25f, instance.overlayCoords(),
                instance.getLightCoordsWithEmission(0, 0), 0, 1, 0);
        var target = ByteBuffer.allocateDirect(44).order(ByteOrder.nativeOrder());
        DirStrikeGroundEffect.putVertices(new PoseStack().last(), target, List.of(vertex), new Vector3f(), false);
        assertEquals(44, target.position());
        assertEquals(102 / 255f, target.getFloat(20));
        assertEquals(153 / 255f, target.getFloat(24));
        assertEquals(51 / 255f, target.getFloat(28));
        assertEquals(1f, target.getFloat(32));
        assertEquals(36, target.getShort(36));
        assertEquals(240, target.getShort(38));
    }
}
