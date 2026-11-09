package org.academy.internal.client.render.entitycut;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.academy.api.client.render.cut.CutMesh;
import org.academy.api.client.render.cut.CutTriangle;
import org.academy.api.client.render.cut.CutVertex;
import org.academy.api.client.render.entitycut.EntityVisualSnapshot;
import org.academy.api.client.render.entitycut.EntityVisualSnapshotProvider;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Captures ModelPart submissions and posed custom geometry, including GeckoLib bone rendering. */
public final class VanillaEntitySnapshot implements EntityVisualSnapshotProvider {
    private static final int MAX_TRIANGLES = 16_384;

    @Override
    public Optional<EntityVisualSnapshot> capture(LivingEntity entity, float partialTick) {
        var mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        var state = dispatcher.extractEntity(entity, partialTick);
        var renderer = dispatcher.getRenderer(state);
        if (state.isInvisible) return Optional.empty();
        var collector = new Collector();
        var pose = new PoseStack();
        var offset = renderer.getRenderOffset(state);
        pose.translate(offset.x, offset.y, offset.z);
        renderer.submit(state, pose, collector, mc.gameRenderer.gameRenderState().levelRenderState.cameraRenderState);
        if (collector.triangles.isEmpty()) return Optional.empty();
        return Optional.of(new EntityVisualSnapshot(new CutMesh(collector.triangles), collector.materials,
                new Vec3(state.x, state.y, state.z), entity.getDeltaMovement().scale(20), collector.omitted));
    }

    private static final class Collector implements SubmitNodeCollector {
        private final List<CutTriangle> triangles = new ArrayList<>();
        private final Map<Integer, RenderType> materials = new HashMap<>();
        private int nextComponent;
        private int omitted;

        @Override public OrderedSubmitNodeCollector order(int order) { return this; }

        @Override
        public <S> void submitModel(Model<? super S> model, S state, PoseStack pose, RenderType type,
                                    int light, int overlay, int color, TextureAtlasSprite sprite, int outline,
                                    ModelFeatureRenderer.CrumblingOverlay crumbling) {
            int material = materials.size();
            materials.put(material, type);
            model.setupAnim(state);
            var visibility = net.neoforged.neoforge.client.ClientHooks.updateModelVisibility(model, state);
            try {
                model.root().visit(pose, (transform, path, cubeIndex, cube) -> {
                    if (!visible(model.root(), path)) return;
                    int component = nextComponent++;
                    for (var polygon : cube.polygons) {
                        var normal = transform.transformNormal(polygon.normal(), new Vector3f());
                        var vertices = new CutVertex[polygon.vertices().length];
                        for (int i = 0; i < vertices.length; i++) {
                            var vertex = polygon.vertices()[i];
                            var position = transform.pose().transformPosition(vertex.worldX(), vertex.worldY(), vertex.worldZ(), new Vector3f());
                            vertices[i] = new CutVertex(new Vec3(position.x, position.y, position.z),
                                    sprite == null ? vertex.u() : sprite.getU(vertex.u()),
                                    sprite == null ? vertex.v() : sprite.getV(vertex.v()),
                                    new Vec3(normal.x, normal.y, normal.z), color, light,
                                    // Frozen fragments must not retain a momentary red hurt flash for eight seconds.
                                    (overlay & 0xFFFF) | net.minecraft.client.renderer.texture.OverlayTexture.v(false) << 16);
                        }
                        for (int i = 1; i + 1 < vertices.length; i++) {
                            if (triangles.size() >= MAX_TRIANGLES) throw new IllegalArgumentException("Entity cut snapshot exceeds triangle budget");
                            triangles.add(new CutTriangle(material, component, vertices[0], vertices[i], vertices[i + 1]));
                        }
                    }
                });
            } finally {
                net.neoforged.neoforge.client.ClientHooks.resetVisibility(visibility);
            }
        }

        private static boolean visible(ModelPart root, String path) {
            var part = root;
            if (!part.visible) return false;
            for (String child : path.split("/")) {
                if (child.isEmpty()) continue;
                part = part.getChild(child);
                if (!part.visible) return false;
            }
            return !part.skipDraw;
        }

        // Non-model submissions are explicitly counted; the prototype never pretends they were captured.
        @Override public void submitItem(PoseStack pose, ItemDisplayContext context, int light, int overlay, int outline,
                                         int[] tints, List<BakedQuad> quads, ItemStackRenderState.FoilType foil) { omitted++; }
        @Override public void submitCustomGeometry(PoseStack pose, RenderType type, CustomGeometryRenderer renderer) {
            int material = materials.size();
            materials.put(material, type);
            var vertices = new CutVertexCapture(triangles, material, type.primitiveTopology(), () -> nextComponent++);
            // GeckoLib performs bone posing and layer transforms inside this deferred callback.
            var isolated = new PoseStack();
            isolated.last().set(pose.last());
            renderer.render(isolated.last(), vertices);
            vertices.finish();
        }
        @Override public void submitMovingBlock(PoseStack pose, MovingBlockRenderState state, int outline) { omitted++; }
        @Override public void submitBlockModel(PoseStack pose, RenderType type, List<BlockStateModelPart> parts,
                                               int[] tints, int light, int overlay, int outline) { omitted++; }
        @Override public void submitBreakingBlockModel(PoseStack pose, List<BlockStateModelPart> parts, int progress) { omitted++; }
        @Override public void submitShadow(PoseStack pose, float radius, List<EntityRenderState.ShadowPiece> pieces) {}
        @Override public void submitNameTag(PoseStack pose, Vec3 attachment, int offset, Component name, boolean seeThrough, int light, CameraRenderState camera) {}
        @Override public void submitText(PoseStack pose, float x, float y, FormattedCharSequence text, boolean shadow,
                                         Font.DisplayMode mode, int light, int color, int background, int outline) {}
        @Override public void submitFlame(PoseStack pose, EntityRenderState state, Quaternionf rotation) {}
        @Override public void submitLeash(PoseStack pose, EntityRenderState.LeashState state) { omitted++; }
        @Override public void submitShapeOutline(PoseStack pose, VoxelShape shape, RenderType type, int color, float width, boolean afterTerrain) {}
        @Override public void submitQuadParticleGroup(QuadParticleRenderState particles) { omitted++; }
        @Override public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {}
    }
}
