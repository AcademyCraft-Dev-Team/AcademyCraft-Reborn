package org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.FastColor.ARGB32;
import org.academy.internal.common.ability.accelerator.skills.lv2.dirstrike.DirStrike.Client.DirStrikeGroundEffect;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DirStrikeVertexTest {
    @Test
    void shadedTintAndSmoothLightSurviveVertexPacking() {
        var vertices = new ArrayList<DirStrikeGroundEffect.CachedVertex>();
        var capture = new DirStrikeGroundEffect.MeshCapture(vertices);
        capture.addVertex(1, 2, 3)
                .setColor(ARGB32.multiply(0xffcccccc, 0xff80c040))
                .setUv(0.5f, 0.25f)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setUv2(36, 240)
                .setNormal(0, 1, 0);
        var target = ByteBuffer.allocateDirect(44).order(ByteOrder.nativeOrder());
        DirStrikeGroundEffect.putVertices(new PoseStack().last(), target, vertices, new Vector3f(), false);
        assertEquals(44, target.position());
        assertEquals(102 / 255f, target.getFloat(20));
        assertEquals(153 / 255f, target.getFloat(24));
        assertEquals(51 / 255f, target.getFloat(28));
        assertEquals(1f, target.getFloat(32));
        assertEquals(36, target.getShort(36));
        assertEquals(240, target.getShort(38));
    }
}
