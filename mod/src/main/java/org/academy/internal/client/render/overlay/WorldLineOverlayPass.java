package org.academy.internal.client.render.overlay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import org.academy.AcademyCraft;
import org.academy.api.client.compatibility.IrisIntegration;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.MatrixStack;
import org.academy.api.client.render.Render;
import org.joml.Matrix4fc;
import org.academy.api.client.render.AvatarBackPose;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;

public final class WorldLineOverlayPass {
    private static final Logger LOGGER = AcademyCraft.getLogger();
    private static final PerFrameRenderQueue<OverlayInstance> WORLD_QUEUE = new PerFrameRenderQueue<>();
    private static final SubmitNodeStorage WORLD_STORAGE = new SubmitNodeStorage();
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();
    private static boolean worldPassAvailable = true;
    private static boolean collectingEntities;
    private static @Nullable SubmitNodeCollector irisBlockCollector;
    private static boolean hasFeatures;

    static {
        LevelRenderEvent.registerGeometryRouter(new LevelRenderEvent.GeometryRouter() {
            @Override
            public boolean accepts(RenderType renderType) {
                return WorldLineOverlayPass.accepts(renderType);
            }

            @Override
            public void submitCustomGeometry(LevelRenderEvent event, RenderType renderType,
                                             BiConsumer<MatrixStack, VertexConsumer> renderer) {
                WorldLineOverlayPass.submit(
                        event.poseStack(), renderType, event.getMatrixStack().copy(), renderer);
            }

            @Override
            public void submitPoseGeometry(LevelRenderEvent event, RenderType renderType,
                                           SubmitNodeCollector.CustomGeometryRenderer renderer) {
                WorldLineOverlayPass.submitPose(event.poseStack(), renderType, renderer);
            }
        });
    }

    private WorldLineOverlayPass() {
    }

    public static void beginFrame(ClientLevel level) {
        if (hasFeatures) drain();
        collectingEntities = false;
        irisBlockCollector = null;
        WORLD_QUEUE.beginFrame(level);
    }

    public static void beginEntities() {
        AvatarBackPose.clear();
        collectingEntities = !IrisIntegration.isRenderingShadowPass();
    }

    public static boolean collectingEntities() {
        return collectingEntities;
    }

    public static boolean endEntities() {
        var mainPass = collectingEntities;
        collectingEntities = false;
        return mainPass;
    }

    public static <S extends LivingEntityRenderState> void submitCloudroom(
            EntityModel<? super S> model, S state, PoseStack poses, RenderType renderType) {
        if (!collectingEntities || !worldPassAvailable) return;
        WORLD_STORAGE.order(2).submitModel(model, state, poses, renderType, LightCoordsUtil.FULL_BRIGHT,
                OverlayTexture.NO_OVERLAY, 0);
        hasFeatures = true;
    }

    public static void beginBlockEntities(SubmitNodeCollector output) {
        irisBlockCollector = worldPassAvailable && IrisIntegration.isShaderPackInUse()
                && !IrisIntegration.isRenderingShadowPass() ? output : null;
    }

    public static void endBlockEntities() {
        irisBlockCollector = null;
    }

    public static SubmitNodeCollector blockEffects(SubmitNodeCollector output) {
        if (output != irisBlockCollector) return output;
        hasFeatures = true;
        return WORLD_STORAGE;
    }

    public static boolean accepts(RenderType renderType) {
        return renderType == Render.RenderTypes.MINE_DETECT_LINES
                || renderType == Render.RenderTypes.TELEPORT_CURSOR;
    }

    public static void submit(PoseStack poseStack, RenderType renderType, MatrixStack matrixStack,
                              BiConsumer<MatrixStack, VertexConsumer> renderer) {
        var poseSnapshot = new PoseStack();
        poseSnapshot.last().set(poseStack.last());
        var matrixSnapshot = matrixStack.copy();
        WORLD_QUEUE.add(new OverlayInstance(
                poseSnapshot,
                renderType,
                (_, vertexConsumer) -> renderer.accept(matrixSnapshot, vertexConsumer)
        ));
    }

    public static void submitPose(PoseStack poseStack, RenderType renderType,
                                  SubmitNodeCollector.CustomGeometryRenderer renderer) {
        var poseSnapshot = new PoseStack();
        poseSnapshot.last().set(poseStack.last());
        WORLD_QUEUE.add(new OverlayInstance(poseSnapshot, renderType, renderer));
    }

    public static void renderWorld(FeatureRenderDispatcher dispatcher, Matrix4fc modelViewMatrix) {
        var minecraft = Minecraft.getInstance();
        var overlays = WORLD_QUEUE.consume(minecraft.level);
        if (!worldPassAvailable || overlays.isEmpty() && !hasFeatures) return;

        try {
            for (var overlay : overlays) {
                WORLD_STORAGE.submitCustomGeometry(
                        overlay.poseStack(),
                        overlay.renderType(),
                        overlay.renderer()
                );
            }
            withModelView(modelViewMatrix, () -> {
                var mainTarget = minecraft.gameRenderer.mainRenderTarget();
                var colorTexture = mainTarget.getColorTextureView();
                var depthTexture = mainTarget.getDepthTextureView();
                if (colorTexture == null) return;
                try (var frame = dispatcher.prepareFrame(WORLD_STORAGE);
                     var renderPass = RenderSystem.getDevice()
                             .createCommandEncoder()
                             .createRenderPass(() -> "World line overlay", Render.passLayout(depthTexture), colorTexture,
                                     Optional.empty(), depthTexture, OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(renderPass);
                    FeatureRenderDispatcher.renderAllFeatures(renderPass, frame);
                }
            });
        } catch (Throwable throwable) {
            worldPassAvailable = false;
            if (FAILURE_LOGGED.compareAndSet(false, true)) {
                LOGGER.warn(
                        "World overlay pass failed and has been disabled for this session.",
                        throwable
                );
            }
        } finally {
            drain();
        }
    }

    public static void clear() {
        WORLD_QUEUE.clear();
        drain();
    }

    private static void drain() {
        hasFeatures = false;
        WORLD_STORAGE.drainPhases(ignored -> {
        });
    }

    private static void withModelView(Matrix4fc modelViewMatrix, Runnable action) {
        var modelViewStack = RenderSystem.getModelViewStack();
        modelViewStack.pushMatrix();
        try {
            modelViewStack.set(modelViewMatrix);
            action.run();
        } finally {
            modelViewStack.popMatrix();
        }
    }

    private record OverlayInstance(
            PoseStack poseStack,
            RenderType renderType,
            SubmitNodeCollector.CustomGeometryRenderer renderer
    ) {
    }
}
