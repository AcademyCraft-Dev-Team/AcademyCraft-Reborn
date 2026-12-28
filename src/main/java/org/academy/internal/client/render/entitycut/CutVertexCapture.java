package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.phys.Vec3;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** Captures already posed geometry, without retaining renderer, model or animation references. */
public final class CutVertexCapture implements VertexConsumer {
    private final List<CutTriangle> output;
    private final List<CutVertex> face = new ArrayList<>(4);
    private final IntSupplier components;
    private final @Nullable TextureAtlasSprite sprite;
    private final int material, verticesPerFace;
    private int component, segmentStart;
    private boolean segmentExplicit;
    private Vec3 position;
    private Vec3 normal = new Vec3(0, 1, 0);
    private int color = -1, light, overlay;
    private float u, v;

    CutVertexCapture(List<CutTriangle> output, int material, PrimitiveTopology topology, IntSupplier components) {
        this(output, material, topology, components, null);
    }

    CutVertexCapture(List<CutTriangle> output, int material, PrimitiveTopology topology, IntSupplier components,
                     @Nullable TextureAtlasSprite sprite) {
        this.output = output;
        this.material = material;
        this.verticesPerFace = topology == PrimitiveTopology.QUADS ? 4 : topology == PrimitiveTopology.TRIANGLES ? 3 : 0;
        if (verticesPerFace == 0) throw new IllegalArgumentException("Unsupported snapshot topology " + topology);
        this.components = components;
        this.sprite = sprite;
        this.segmentStart = output.size();
        component = components.getAsInt();
    }

    /** Cube boundaries preserve separate closed components, including touching or overlapping cubes. */
    public static void beginComponent(VertexConsumer consumer) {
        if (consumer instanceof CutVertexCapture capture) capture.beginComponent();
    }

    private void beginComponent() {
        flushVertex();
        if (!face.isEmpty()) throw new IllegalArgumentException("Incomplete face at cube boundary");
        finalizeImplicitSegment();
        segmentExplicit = true;
        component = components.getAsInt();
        segmentStart = output.size();
    }

    void finish() {
        flushVertex();
        if (!face.isEmpty()) throw new IllegalArgumentException("Incomplete submitted face");
        finalizeImplicitSegment();
    }

    private void finalizeImplicitSegment() {
        if (!segmentExplicit && output.size() - segmentStart > 1) {
            CutComponentSplitter.assignComponents(output, segmentStart, component, components);
        }
    }

    private void flushVertex() {
        if (position == null) return;
        face.add(new CutVertex(position, u, v, normal, color, light,
                (overlay & 0xFFFF) | OverlayTexture.v(false) << 16));
        position = null;
        if (face.size() != verticesPerFace) return;
        for (int i = 1; i < face.size() - 1; i++) {
            if (output.size() >= 16_384) throw new IllegalArgumentException("Snapshot triangle budget exceeded");
            var a = face.getFirst();
            var b = face.get(i);
            var c = face.get(i + 1);
            if (b.position().subtract(a.position()).cross(c.position().subtract(a.position())).lengthSqr() > 1.0e-16) {
                output.add(new CutTriangle(material, component, a, b, c));
            }
        }
        face.clear();
    }

    @Override public @NonNull VertexConsumer addVertex(float x, float y, float z) {
        flushVertex();
        position = new Vec3(x, y, z);
        color = -1;
        normal = new Vec3(0, 1, 0);
        u = v = 0;
        light = overlay = 0;
        return this;
    }
    @Override public @NonNull VertexConsumer setColor(int r, int g, int b, int a) {
        return setColor(a << 24 | r << 16 | g << 8 | b);
    }
    @Override public @NonNull VertexConsumer setColor(int value) { color = value; return this; }
    @Override public @NonNull VertexConsumer setUv(float u, float v) {
        this.u = sprite == null ? u : sprite.getU(u);
        this.v = sprite == null ? v : sprite.getV(v);
        return this;
    }
    @Override public @NonNull VertexConsumer setUv1(int u, int v) { overlay = u & 0xFFFF | v << 16; return this; }
    @Override public @NonNull VertexConsumer setUv2(int u, int v) { light = u & 0xFFFF | v << 16; return this; }
    @Override public @NonNull VertexConsumer setNormal(float x, float y, float z) { normal = new Vec3(x, y, z); return this; }
    @Override public @NonNull VertexConsumer setLineWidth(float width) { return this; }
}
