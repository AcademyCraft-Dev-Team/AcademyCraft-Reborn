package org.academy.internal.client.render.vfx;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.academy.api.client.render.post.DirectionalFieldRenderer;
import org.academy.api.client.render.post.GlowEffect;
import org.academy.api.client.render.post.PostEffect;
import org.academy.api.client.render.post.WorldSurfaceMasks;
import org.academy.api.client.render.vfx.VfxManager;
import org.academy.api.client.render.vfxgraph.render.GraphCamera;
import org.academy.api.client.render.vfxgraph.runtime.VfxGraphManager;
import org.academy.internal.client.ability.aeromanip.FlowSenseClient;
import org.academy.internal.client.ability.electromaster.mine.MineDetectClient;
import org.academy.internal.client.ability.mentalout.WideAreaInterferenceClientState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class WorldEffectsPass {
    private WorldEffectsPass() {
    }

    public static void render(CameraRenderState camera, Matrix4f projection) {
        var stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        try {
            stack.set(camera.viewRotationMatrix);
            WideAreaInterferenceClientState.captureRenderCamera(
                    camera.pos, camera.viewRotationMatrix, camera.projectionMatrix);
            VfxManager.INSTANCE.renderFrame();
            var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            var target = main.getColorTextureView();
            if (target != null) {
                var graphCamera = GraphCamera.fromGameCamera(
                        new Vector3f((float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z),
                        new Matrix4f(camera.viewRotationMatrix), new Matrix4f(projection));
                VfxGraphManager.INSTANCE.renderFrame(target, main.getDepthTextureView(), graphCamera);
            }
            SpacialExcisionVfxClient.prepareSourceValidation(projection);
            PostEffect.pre();
            SpacialExcisionVfxClient.renderPost();
            WorldSurfaceMasks.renderEntities();
            DirectionalFieldRenderer.renderStyled(camera.pos, camera.viewRotationMatrix, camera.projectionMatrix,
                    InterferenceFieldClient.styledAreas());
            GlowEffect.getInstance().process();
            PostEffect.post();
            MineDetectClient.render(camera.pos, camera.viewRotationMatrix, camera.projectionMatrix);
            FlowSenseClient.render(camera.pos, camera.viewRotationMatrix, camera.projectionMatrix);
        } finally {
            stack.popMatrix();
        }
    }
}
