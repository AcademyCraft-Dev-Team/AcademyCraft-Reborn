package org.academy.api.client.render.post;

import net.minecraft.client.renderer.MultiBufferSource;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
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
import java.util.List;

public final class WorldSurfaceMasks {
    private record EntityDraw(EntityRenderState state, CameraRenderState camera, double x, double y, double z,
                              Matrix4f pose, Matrix3f normal, boolean selected) {
    }


    private static final List<EntityDraw> ENTITIES = new ArrayList<>();
    private static List<DirectionalArea> areas = List.of();
    private static @Nullable TextureTarget transparent, entities, selected;
    private static @Nullable Runnable translucent;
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
        translucent = null;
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
        if (active() && !maskPassActive) translucent = replay;
    }

    public static void captureMasks() {
        if (!active() || maskPassActive) return;
        var sceneDepth = sceneDepth();
        if (sceneDepth == null) return;
        ensureTargets();
        maskPassActive = true;
        try {
            prepare(transparent, sceneDepth);
            if (translucent != null) translucent.run();
            replay(entities, false, sceneDepth);
            replay(selected, true, sceneDepth);
            ready = true;
        } finally {
            maskPassActive = false;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }

    private static void prepare(TextureTarget target, GpuTextureView sceneDepth) {
        var commands = Graphics.getDevice().createCommandEncoder();
        commands.clearColorTexture(Graphics.colorTexture(target), new Vector4f());
        commands.copyTextureToTexture(sceneDepth.texture(), java.util.Objects.requireNonNull(Graphics.depthTexture(target)),
                0, 0, 0, 0, 0, target.width, target.height);
        target.bindWrite(true);
    }

    private static void ensureTargets() {
        var main = Minecraft.getInstance().getMainRenderTarget();
        if (transparent != null && transparent.width == main.width && transparent.height == main.height) return;
        releaseTargets();
        transparent = target("Transparent material mask", main);
        entities = target("Visible entity mask", main);
        selected = target("Selected entity mask", main);
    }

    private static TextureTarget target(String name, RenderTarget main) {
        return Graphics.target(name, main.width, main.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
    }

    private static void replay(TextureTarget output, boolean onlySelected, GpuTextureView sceneDepth) {
        prepare(output, sceneDepth);
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        try (var storage = new ByteBufferBuilder(65536)) {
            var buffers = MultiBufferSource.immediate(storage);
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
        translucent = null;
        ready = false;
        releaseTargets();
    }

    private static void releaseTargets() {
        for (var target : new @Nullable TextureTarget[]{transparent, entities, selected})
            if (target != null) target.destroyBuffers();
        transparent = entities = selected = null;
    }

    public static void close() {
        reset();
    }
}
