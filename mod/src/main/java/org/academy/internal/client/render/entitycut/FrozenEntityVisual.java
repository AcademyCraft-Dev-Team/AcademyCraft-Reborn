package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.academy.AcademyCraft;
import org.academy.api.client.render.LevelRenderEvent;
import org.academy.api.client.render.Render;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class FrozenEntityVisual {
    private final EntityVisualSnapshot snapshot;
    private final List<Group> groups;
    private final CutRenderReadiness presentation;
    private final double minimumY, height;
    private long renderedFrames;

    public FrozenEntityVisual(EntityVisualSnapshot snapshot) {
        if (snapshot.mesh().isEmpty()) throw new IllegalArgumentException("Frozen model must contain geometry");
        this.snapshot = snapshot;
        minimumY = snapshot.mesh().triangles().stream().flatMap(triangle -> triangle.vertices().stream())
                .mapToDouble(vertex -> vertex.position().y).min().orElse(0);
        height = Math.max(.01, snapshot.mesh().triangles().stream().flatMap(triangle -> triangle.vertices().stream())
                .mapToDouble(vertex -> vertex.position().y).max().orElse(1) - minimumY);
        var triangles = new LinkedHashMap<Integer, List<CutTriangle>>();
        for (var triangle : snapshot.mesh().triangles())
            triangles.computeIfAbsent(triangle.materialId(), ignored -> new ArrayList<>()).add(triangle);
        var result = new ArrayList<Group>();
        for (var entry : triangles.entrySet()) {
            var material = snapshot.materials().get(entry.getKey());
            if (material == null) throw new IllegalArgumentException("Missing frozen entity material");
            for (var element : material.format().getElements()) {
                var supported = DefaultVertexFormat.ENTITY.getElement(element.name());
                if (supported == null || !supported.format().equals(element.format()))
                    throw new IllegalArgumentException("Unsupported frozen entity vertex attribute");
            }
            var topology = material.primitiveTopology();
            if (topology != PrimitiveTopology.QUADS && topology != PrimitiveTopology.TRIANGLES)
                throw new IllegalArgumentException("Unsupported frozen entity topology");
            result.add(new Group(material, topology == PrimitiveTopology.QUADS, List.copyOf(entry.getValue())));
        }
        groups = List.copyOf(result);
        presentation = new CutRenderReadiness(groups.size() + 1);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, CutVertex vertex, boolean prismatic, float progress) {
        int color = vertex.color();
        if (prismatic) {
            float hue = (float) (vertex.position().y * .24 + vertex.position().x * .12 + progress * .18);
            int rainbow = Mth.hsvToRgb(hue - (float) Math.floor(hue), .68f, 1);
            int r = (int) (((color >> 16) & 255) * .2 + ((rainbow >> 16) & 255) * .8);
            int g = (int) (((color >> 8) & 255) * .2 + ((rainbow >> 8) & 255) * .8);
            int b = (int) ((color & 255) * .2 + (rainbow & 255) * .8);
            color = (color & 0xFF000000) | r << 16 | g << 8 | b;
        }
        vertices.addVertex(pose, (float) vertex.position().x, (float) vertex.position().y, (float) vertex.position().z)
                .setColor(color).setUv(vertex.u(), vertex.v()).setOverlay(vertex.overlay())
                .setLight(prismatic ? 0xF000F0 : vertex.light())
                .setNormal(pose, (float) vertex.normal().x, (float) vertex.normal().y, (float) vertex.normal().z);
    }

    private static void shell(VertexConsumer vertices, PoseStack.Pose pose, CutVertex vertex, boolean prismatic) {
        var point = vertex.position().add(vertex.normal().scale(.004));
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(prismatic ? 0x48C9E3EE : 0x22D3EBEF);
    }

    public EntityVisualSnapshot snapshot() {
        return snapshot;
    }

    public boolean ready() {
        return presentation.ready();
    }

    public boolean failed() {
        return presentation.failed();
    }

    public long renderedFrames() {
        return renderedFrames;
    }

    public void render(LevelRenderEvent event, boolean prismatic, float progress) {
        render(event, prismatic, progress, Vec3.ZERO);
    }

    public void render(LevelRenderEvent event, boolean prismatic, float progress, Vec3 displacement) {
        if (failed()) return;
        var pose = new PoseStack();
        pose.last().set(event.poseStack().last());
        var offset = snapshot.origin().add(displacement).subtract(event.getCameraPosition());
        pose.translate(offset.x, offset.y, offset.z);
        for (int index = 0; index < groups.size(); index++) {
            var group = groups.get(index);
            int materialIndex = index;
            event.submitPoseGeometry(pose, group.material, (transform, vertices) -> {
                try {
                    for (var triangle : group.triangles) {
                        vertex(vertices, transform, triangle.a(), prismatic, progress);
                        vertex(vertices, transform, triangle.b(), prismatic, progress);
                        vertex(vertices, transform, triangle.c(), prismatic, progress);
                        if (group.quads) vertex(vertices, transform, triangle.c(), prismatic, progress);
                    }
                    presentation.submitted(materialIndex);
                } catch (RuntimeException | LinkageError failure) {
                    fail(failure);
                }
            });
        }
        event.submitPoseGeometry(pose, Render.RenderTypes.POS_COLOR_QUADS_NO_DEPTH_WRITE, (transform, vertices) -> {
            try {
                if (prismatic) {
                    for (var triangle : snapshot.mesh().triangles()) {
                        prism(vertices, transform, triangle.a(), progress);
                        prism(vertices, transform, triangle.b(), progress);
                        prism(vertices, transform, triangle.c(), progress);
                        prism(vertices, transform, triangle.c(), progress);
                    }
                }
                for (var triangle : snapshot.mesh().triangles()) {
                    shell(vertices, transform, triangle.a(), prismatic);
                    shell(vertices, transform, triangle.b(), prismatic);
                    shell(vertices, transform, triangle.c(), prismatic);
                    shell(vertices, transform, triangle.c(), prismatic);
                }
                presentation.submitted(groups.size());
                renderedFrames++;
            } catch (RuntimeException | LinkageError failure) {
                fail(failure);
            }
        });
    }

    private void fail(Throwable failure) {
        presentation.fail();
        AcademyCraft.LOGGER.debug("Frozen entity material could not draw", failure);
    }

    private void prism(VertexConsumer vertices, PoseStack.Pose pose, CutVertex vertex, float progress) {
        float hue = (float) ((vertex.position().y - minimumY) / height * .85 + vertex.position().x * .08 + progress * .1);
        int color = Mth.hsvToRgb(hue - (float) Math.floor(hue), .75f, 1) & 0xFFFFFF;
        var point = vertex.position().add(vertex.normal().scale(.002));
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(0x88000000 | color);
    }

    private record Group(RenderType material, boolean quads, List<CutTriangle> triangles) {
    }
}
