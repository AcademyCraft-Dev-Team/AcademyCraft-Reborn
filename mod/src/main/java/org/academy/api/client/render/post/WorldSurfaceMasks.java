package org.academy.api.client.render.post;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import org.academy.api.client.render.vfxgraph.runtime.VfxCleanup;
import org.academy.api.client.render.gpu.Graphics;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import org.academy.api.client.render.gpu.GpuFormat;
import org.academy.api.client.render.gpu.GpuTextureView;
import net.minecraft.client.Minecraft;
import org.academy.api.client.render.state.EntityRenderState;
import org.academy.api.client.render.state.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.academy.api.common.util.DirectionalArea;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

public final class WorldSurfaceMasks {
    private record EntityDraw(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
                              Matrix4f pose, Matrix3f normal, boolean selected) {
    }


    private static final List<EntityDraw> ENTITIES = new ArrayList<>();
    private static List<DirectionalArea> areas = List.of();
    private static @Nullable TextureTarget transparent, entities, selected;
    private static boolean translucentCaptured;
    private static boolean ready;
    private static boolean maskPassActive;

    private WorldSurfaceMasks() {
    }

    public static boolean active() {
        return !areas.isEmpty();
    }

    public static boolean ready() {
        return ready;
    }

    public static @Nullable GpuTextureView sceneDepth() {
        return Graphics.depthView(Minecraft.getInstance().getMainRenderTarget());
    }

    public static @Nullable TextureTarget transparent() {
        return transparent;
    }

    public static @Nullable TextureTarget entities() {
        return entities;
    }

    public static @Nullable TextureTarget selected() {
        return selected;
    }

    public static void beginFrame(List<DirectionalArea> regions) {
        areas = regions;
        ENTITIES.clear();
        translucentCaptured = false;
        ready = false;
        if (regions.isEmpty()) releaseTargets();
    }

    public static void capture(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack pose) {
        if (!active() || maskPassActive || state.isInvisible) return;
        var center = new Vec3(state.x, state.y + state.boundingBoxHeight / 2, state.z);
        double margin = Math.max(state.boundingBoxHeight, state.boundingBoxWidth);
        if (areas.stream().noneMatch(a -> center.distanceTo(a.origin()) <= a.radius() + margin)) return;
        ENTITIES.add(new EntityDraw(state, camera, x, y, z, new Matrix4f(pose.last().pose()),
                new Matrix3f(pose.last().normal()), areas.stream().anyMatch(a -> a.contains(center))));
    }

    public static void recordTranslucent(Runnable replay) {
        if (!active() || maskPassActive) return;
        var client = Minecraft.getInstance();
        var layer = Minecraft.useShaderTransparency() ? client.levelRenderer.getTranslucentTarget() : null;
        var depth = layer != null ? Graphics.depthView(layer) : sceneDepth();
        if (depth == null || depth.isClosed()) return;
        ensureTargets();
        var target = transparent;
        if (target == null) return;
        copyDepth(target, depth);
        var commands = Graphics.getDevice().createCommandEncoder();
        if (layer != null) {
            commands.copyTextureToTexture(Graphics.colorTexture(layer), Graphics.colorTexture(target),
                    0, 0, 0, 0, 0, target.width, target.height);
        } else {
            maskPassActive = true;
            try (var ignored = commands.createRenderPass(() -> "Transparent material mask",
                    Graphics.colorView(target), Optional.of(new Vector4f(0)), Graphics.depthView(target), OptionalDouble.empty())) {
                replay.run();
            } finally {
                maskPassActive = false;
            }
        }
        translucentCaptured = true;
    }

    public static void captureMasks() {
        if (!active() || maskPassActive) return;
        var sceneDepth = sceneDepth();
        if (sceneDepth == null || sceneDepth.isClosed()) return;
        ensureTargets();
        var transparentTarget = transparent;
        var entityTarget = entities;
        var selectedTarget = selected;
        if (transparentTarget == null || entityTarget == null || selectedTarget == null) return;
        maskPassActive = true;
        try {
            if (!translucentCaptured) prepare(transparentTarget, sceneDepth);
            replay(entityTarget, false, sceneDepth);
            replay(selectedTarget, true, sceneDepth);
            ready = true;
        } finally {
            maskPassActive = false;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }

    private static void prepare(TextureTarget target, GpuTextureView sceneDepth) {
        Graphics.getDevice().createCommandEncoder().clearColorTexture(Graphics.colorTexture(target), new Vector4f(0));
        copyDepth(target, sceneDepth);
        target.bindWrite(true);
    }

    private static void copyDepth(TextureTarget target, GpuTextureView depth) {
        Graphics.getDevice().createCommandEncoder().copyTextureToTexture(depth.texture(),
                Objects.requireNonNull(Graphics.depthTexture(target)), 0, 0, 0, 0, 0, target.width, target.height);
    }

    private static void ensureTargets() {
        var main = Minecraft.getInstance().getMainRenderTarget();
        if (transparent != null && entities != null && selected != null
                && transparent.width == main.width && transparent.height == main.height) return;
        releaseTargets();
        try {
            transparent = target("Transparent material mask", main);
            entities = target("Visible entity mask", main);
            selected = target("Selected entity mask", main);
        } catch (RuntimeException | Error failure) {
            try {
                releaseTargets();
            } catch (RuntimeException | Error secondary) {
                failure.addSuppressed(secondary);
            }
            throw failure;
        }
    }

    private static TextureTarget target(String name, RenderTarget main) {
        return Graphics.target(name, main.width, main.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
    }

    private static void replay(TextureTarget output, boolean onlySelected, GpuTextureView sceneDepth) {
        prepare(output, sceneDepth);
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        try (var storage = new ByteBufferBuilder(65536);
             var armor = new ByteBufferBuilder(1536);
             var glint = new ByteBufferBuilder(1536);
             var translucent = new ByteBufferBuilder(1536);
             var entityGlint = new ByteBufferBuilder(1536);
             var direct = new ByteBufferBuilder(1536)) {
            var layers = new LinkedHashMap<RenderType, ByteBufferBuilder>();
            layers.put(RenderType.armorEntityGlint(), armor);
            layers.put(RenderType.glint(), glint);
            layers.put(RenderType.glintTranslucent(), translucent);
            layers.put(RenderType.entityGlint(), entityGlint);
            layers.put(RenderType.entityGlintDirect(), direct);
            var buffers = MultiBufferSource.immediateWithBuffers(layers, storage);
            for (var draw : ENTITIES) {
                if (onlySelected && !draw.selected) continue;
                var entity = draw.state.entity;
                if (entity == null) continue;
                var renderer = dispatcher.getRenderer(entity);
                var offset = renderer.getRenderOffset(entity, draw.state.partialTick);
                var pose = new PoseStack();
                pose.last().pose().set(draw.pose);
                pose.last().normal().set(draw.normal);
                pose.translate(draw.x + offset.x, draw.y + offset.y, draw.z + offset.z);
                renderer.render(entity, entity.getYRot(), draw.state.partialTick, pose, buffers, draw.state.lightCoords);
            }
            buffers.endBatch();
        }
    }

    public static void reset() {
        areas = List.of();
        ENTITIES.clear();
        ready = false;
        releaseTargets();
    }

    private static void releaseTargets() {
        translucentCaptured = ready = false;
        var previous = new @Nullable TextureTarget[]{transparent, entities, selected};
        transparent = entities = selected = null;
        var failures = new VfxCleanup();
        for (var target : previous)
            if (target != null) failures.attempt(target::destroyBuffers);
        failures.finish();
    }

    public static void close() {
        reset();
    }
}
